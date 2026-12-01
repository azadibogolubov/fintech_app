import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.security.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AEP (A-Comm Evidence Protocol) demo evidence service. JDK 21+, no dependencies.
 * Run: java AepServer.java [port]   (default 8080). In-memory, demo only.
 *
 * Modeled on the public AEP v1.0.1 spec. Simplifications are marked "SPEC NOTE".
 */
public class AepServer {

    // ------------------------------------------------------------------ helpers
    static Map<String, Object> m(Object... kv) {                 // null-tolerant ordered map
        var out = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) { return (Map<String, Object>) o; }

    /** Canonical JSON: sorted keys, no whitespace. Integers only (minor units), no floats. */
    static String canon(Object o) {
        return switch (o) {
            case null -> "null";
            case String s -> quote(s);
            case Number n -> n.toString();
            case Boolean b -> b.toString();
            case Map<?, ?> mp -> {
                var sorted = new TreeMap<String, Object>();
                mp.forEach((k, v) -> sorted.put(String.valueOf(k), v));
                var sb = new StringBuilder("{");
                sorted.forEach((k, v) -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append(quote(k)).append(':').append(canon(v));
                });
                yield sb.append('}').toString();
            }
            case List<?> l -> {
                var sb = new StringBuilder("[");
                for (int i = 0; i < l.size(); i++) { if (i > 0) sb.append(','); sb.append(canon(l.get(i))); }
                yield sb.append(']').toString();
            }
            default -> throw new IllegalArgumentException("unsupported type " + o.getClass());
        };
    }

    static String quote(String s) {
        var sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                default -> sb.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
            }
        }
        return sb.append('"').toString();
    }

    static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(d);
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    /** Pseudonymization (consumer IDs): HMAC-SHA256 with a per-merchant salt. */
    static String hmac(String salt, String data) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(salt.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "hmac:" + HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    // ------------------------------------------------------------------ Ed25519 (JDK 15+)
    static KeyPair newKey() {
        try { return KeyPairGenerator.getInstance("Ed25519").generateKeyPair(); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    static String sign(PrivateKey k, String msg) {
        try {
            var s = Signature.getInstance("Ed25519");
            s.initSign(k);
            s.update(msg.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(s.sign());
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    static boolean verifySig(PublicKey k, String msg, String sigB64) {
        if (k == null || sigB64 == null) return false;
        try {
            var s = Signature.getInstance("Ed25519");
            s.initVerify(k);
            s.update(msg.getBytes(StandardCharsets.UTF_8));
            return s.verify(Base64.getDecoder().decode(sigB64));
        } catch (GeneralSecurityException | IllegalArgumentException e) { return false; }
    }

    /** Stand-in for fetching JWKS / DID documents from the URLs carried in protocol_metadata. */
    static final Map<String, PublicKey> KEY_REGISTRY = new HashMap<>();

    // ------------------------------------------------------------------ artifact model
    /** Hash input = Appendix B ArtifactHashInput; previous_hash is INSIDE the hash input. */
    record Artifact(int seq, String type, String actorType, String actorId, String channel,
                    Map<String, Object> payload, Map<String, Object> metadata,
                    String previousHash, String timestamp, String currentHash, String serverSig) {

        static String hash(String type, String actorType, String actorId, String channel,
                           Map<String, Object> payload, Map<String, Object> metadata,
                           String prev, String ts) {
            return sha256(canon(m(
                    "actor_id", actorId, "actor_type", actorType, "artifact_type", type,
                    "interaction_channel", channel, "metadata", metadata, "payload", payload,
                    "previous_hash", prev, "timestamp", ts)));
        }

        String recompute() { return hash(type, actorType, actorId, channel, payload, metadata, previousHash, timestamp); }
    }

    static Artifact find(List<Artifact> arts, String type) {
        return arts.stream().filter(a -> a.type().equals(type)).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ chain writer
    static class Chain {
        final String txnType;
        final KeyPair serverKey;
        final List<Artifact> artifacts = new ArrayList<>();
        String sealedBundleHash;          // set exactly once, at authorization

        Chain(String txnType, KeyPair serverKey) { this.txnType = txnType; this.serverKey = serverKey; }

        Artifact append(String type, String actorType, String actorId, String channel,
                        Map<String, Object> payload, Map<String, Object> metadata) {
            // sealing model: after authorization only fulfillment may be appended (late-arrival path)
            if (sealedBundleHash != null && !type.equals("fulfillment"))
                throw new IllegalStateException("chain is sealed; only fulfillment may be appended");

            if (type.equals("authorization")) {
                var policy = find(artifacts, "policy");
                if (policy == null) throw new IllegalStateException("policy artifact required before authorization");
                if (!"approved".equals(policy.payload().get("outcome")))
                    throw new IllegalStateException("policy outcome is not approved");
                long cartTotal = ((Number) find(artifacts, "cart").payload().get("total")).longValue();
                if (((Number) payload.get("amount")).longValue() != cartTotal)
                    throw new IllegalStateException("authorization.amount must equal cart.total");
                if (containsPan(payload)) throw new IllegalArgumentException("PAN-like value rejected (PCI-DSS)");
                // 3DS: an approval with a failed authentication is an inconsistent record, so refuse to seal it
                if ("approved".equals(payload.get("result")) && "failed".equals(payload.get("three_ds_result")))
                    throw new IllegalArgumentException("approved authorization with failed 3DS");
            }
            if (type.equals("cart")) {
                long calc = n(payload, "subtotal") + n(payload, "shipping") + n(payload, "tax") - n(payload, "discounts");
                if (calc != n(payload, "total")) throw new IllegalArgumentException("cart total integrity check failed");
            }

            String prev = artifacts.isEmpty() ? null : artifacts.get(artifacts.size() - 1).currentHash();
            String ts = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();   // RFC3339 'Z'
            String h = Artifact.hash(type, actorType, actorId, channel, payload, metadata, prev, ts);
            var a = new Artifact(artifacts.size() + 1, type, actorType, actorId, channel, payload,
                    metadata, prev, ts, h, sign(serverKey.getPrivate(), h));          // Ed25519 over current_hash
            artifacts.add(a);
            if (type.equals("authorization")) sealedBundleHash = h;
            return a;
        }
    }

    static long n(Map<String, Object> p, String k) { return ((Number) p.get(k)).longValue(); }

    // ------------------------------------------------------------------ PCI guard (Luhn scan, 13-19 digits)
    static final Pattern PAN = Pattern.compile("\\b(?:\\d[ -]?){13,19}\\b");

    static boolean containsPan(Object payload) {
        Matcher mt = PAN.matcher(canon(payload));
        while (mt.find()) if (luhn(mt.group().replaceAll("\\D", ""))) return true;
        return false;
    }

    static boolean luhn(String d) {
        int sum = 0; boolean dbl = false;
        for (int i = d.length() - 1; i >= 0; i--) {
            int x = d.charAt(i) - '0';
            if (dbl) { x *= 2; if (x > 9) x -= 9; }
            sum += x; dbl = !dbl;
        }
        return sum % 10 == 0;
    }

    // ------------------------------------------------------------------ verifier
    record Result(boolean valid, boolean hashChainIntact, boolean hashesMatch, boolean signaturesValid,
                  boolean chainComplete, int verified, String strengthTier, List<String> errors) {}

    static Result verify(List<Artifact> arts, PublicKey serverPub, String txnType, String merchantDomain) {
        var errs = new ArrayList<String>();
        boolean linkOk = true, hashOk = true, sigOk = true;
        int good = 0;

        for (int i = 0; i < arts.size(); i++) {
            var a = arts.get(i);
            boolean ok = true;
            String expectedPrev = i == 0 ? null : arts.get(i - 1).currentHash();
            if (!Objects.equals(a.previousHash(), expectedPrev)) {
                linkOk = ok = false; errs.add("seq " + a.seq() + " (" + a.type() + "): previous_hash does not match predecessor");
            }
            if (!MessageDigest.isEqual(a.recompute().getBytes(StandardCharsets.UTF_8),
                                       a.currentHash().getBytes(StandardCharsets.UTF_8))) {
                hashOk = ok = false; errs.add("seq " + a.seq() + " (" + a.type() + "): recomputed hash != stored current_hash");
            }
            if (!verifySig(serverPub, a.currentHash(), a.serverSig())) {
                sigOk = ok = false; errs.add("seq " + a.seq() + " (" + a.type() + "): bad Ed25519 server signature");
            }
            if (ok) good++;
        }

        // --- delegation checks (spec 3.9.11): signatures, domain binding, mandate <-> cart agreement
        String tier = "D";
        var del = find(arts, "delegation");
        var cart = find(arts, "cart");
        if (del != null) {
            var pm = map(del.payload().get("protocol_metadata"));
            var tapW = map(pm.get("agent_identity"));
            var ap2W = map(pm.get("consumer_authorization"));
            var sesW = map(pm.get("session_binding"));

            boolean tap = tapW != null
                    && verifySig(KEY_REGISTRY.get((String) tapW.get("tap_public_key_url")),
                                 tapW.get("tap_domain") + "|" + tapW.get("tap_session_id"), (String) tapW.get("tap_signature"))
                    && merchantDomain.equals(tapW.get("tap_domain"));

            boolean ap2 = false;
            if (ap2W != null) {
                var mandate = map(ap2W.get("ap2_mandate_body"));   // SPEC NOTE: spec carries a canonical-JSON string; map avoids a JSON parser here
                ap2 = verifySig(KEY_REGISTRY.get((String) ap2W.get("ap2_user_public_key_url")),
                                canon(mandate), (String) ap2W.get("ap2_user_signature"));
                if (cart != null && n(mandate, "total") != n(cart.payload(), "total")) {
                    ap2 = false; errs.add("AP2 mandate total != cart.total");
                }
            }
            boolean ses = sesW != null
                    && verifySig(KEY_REGISTRY.get((String) sesW.get("merchant_public_key_url")),
                                 (String) sesW.get("session_id"), (String) sesW.get("merchant_acceptance_signature"));

            var papW = map(pm.get("personal_agent"));      // extension wrapper, not scored in the S/A/B/C/D tier
            if (papW != null && !verifySig(KEY_REGISTRY.get((String) papW.get("pap_public_key_url")),
                    papW.get("pap_session_id") + "|" + papW.get("pap_user_id"), (String) papW.get("pap_session_signature")))
                errs.add("PAP session signature failed verification");

            if (tapW != null && !tap) errs.add("TAP agent identity failed verification");
            if (ap2W != null && !ap2) errs.add("AP2 consumer authorization failed verification");
            if (sesW != null && !ses) errs.add("ACP session binding failed verification");

            tier = tap && ap2 && ses ? "S" : ap2 && ses ? "A" : tap && ses ? "B" : ses ? "C" : "D";
        }

        // SPEC NOTE: spec says 7 (referral types) / 5 (others) but also places delegation in the chain;
        // this demo adds 1 when a delegation artifact is present.
        int expected = (txnType.startsWith("ai_referral") ? 7 : 5) + (del != null ? 1 : 0);
        boolean complete = arts.size() == expected;
        boolean valid = linkOk && hashOk && sigOk && errs.isEmpty();
        return new Result(valid, linkOk, hashOk, sigOk, complete, good, tier, errs);
    }

    // ------------------------------------------------------------------ tamper helper (demo only)
    static List<Artifact> tamper(List<Artifact> src, int idx, String key, Object val, boolean rehash) {
        var out = new ArrayList<>(src);
        var a = src.get(idx);
        var p = new LinkedHashMap<>(a.payload());
        p.put(key, val);
        String h = rehash ? Artifact.hash(a.type(), a.actorType(), a.actorId(), a.channel(), p, a.metadata(), a.previousHash(), a.timestamp())
                          : a.currentHash();
        out.set(idx, new Artifact(a.seq(), a.type(), a.actorType(), a.actorId(), a.channel(), p, a.metadata(),
                a.previousHash(), a.timestamp(), h, a.serverSig()));
        return out;
    }

    static void report(String label, Result r) {
        System.out.printf("%n== %s ==%nvalid=%b chainIntact=%b hashesMatch=%b sigs=%b complete=%b verified=%d tier=%s%n",
                label, r.valid(), r.hashChainIntact(), r.hashesMatch(), r.signaturesValid(), r.chainComplete(), r.verified(), r.strengthTier());
        r.errors().forEach(e -> System.out.println("  ! " + e));
    }

    // ------------------------------------------------------------------ demo service
    static final String DOMAIN = "shop.example.com", SALT = "per-merchant-salt", MERCHANT_ID = "merch_42";
    static final String AGENT_URL = "https://agents.example/jwks", USER_URL = "did:example:user-123",
            MERCHANT_URL = "https://shop.example.com/jwks";
    static final KeyPair AGENT = newKey(), USER = newKey(), MERCHANT = newKey();   // shared by all demo chains
    static {
        KEY_REGISTRY.put(AGENT_URL, AGENT.getPublic());
        KEY_REGISTRY.put(USER_URL, USER.getPublic());
        KEY_REGISTRY.put(MERCHANT_URL, MERCHANT.getPublic());
    }
    static final int TOTAL_STEPS = 8;
    static final String[] NEXT = {"discovery", "referral", "intent", "delegation", "policy", "cart", "authorization", "fulfillment"};
    static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();

    /** One demo transaction: its own chain and evidence-service signing key. */
    static class Session {
        final String id = UUID.randomUUID().toString().substring(0, 8);
        final KeyPair serverKey = newKey();
        final Chain chain = new Chain("ai_referral_agent_session", serverKey);
        final String cartId = "cart_" + UUID.randomUUID().toString().substring(0, 8);
        final String user = hmac(SALT, "user-123");
        final String shipHash = sha256("12 Peachtree St|Atlanta|GA|30303" + SALT);
        final long total = 4999 + 500 + 412;            // minor units
        Artifact backup;
        int backupIdx = -1;

        Artifact next() {
            String agent = "shopper-agent:1.2";
            return switch (chain.artifacts.size()) {
                case 0 -> chain.append("discovery", "agent", "gemini", null, m(
                        "platform", "gemini", "attribution_method", "referral_param", "attribution_confidence", "high",
                        "product_url_cited", "https://shop.example.com/p/trail-shoe",
                        "captured_at", Instant.now().toString(), "idempotency_key", "disc-001"), null);
                case 1 -> chain.append("referral", "user", user, null, m(
                        "referrer_domain", "gemini.google.com", "consumer_ip_hash", hmac(SALT, "203.0.113.7"),
                        "consumer_ip_country", "US", "consent_gpc", false,
                        "captured_at", Instant.now().toString(), "idempotency_key", "ref-001"),
                        m("merchant_id", MERCHANT_ID, "session_id_hash", hmac(SALT, "sess-token-abc")));
                case 2 -> chain.append("intent", "agent", agent, "text_chat", m(
                        "product_id", "sku_trail_shoe", "product_name", "Trail Shoe", "quantity", 1,
                        "unit_price", 4999, "currency", "USD",
                        "captured_at", Instant.now().toString(), "idempotency_key", "int-001"), null);
                case 3 -> {
                    var mandate = m("cart_id", cartId, "total", total, "currency", "USD");
                    String tapMsg = DOMAIN + "|tap-sess-9", papMsg = "pap_sess_55|usr_opaque_91f3", ucpSession = "ucp_sess_77";
                    yield chain.append("delegation", "agent", agent, "text_chat", m("protocol_metadata", m(
                            "protocol", "AP2", "protocol_version", "0.1", "captured_at", Instant.now().toString(),
                            "agent_identity", m(
                                    "tap_signature", sign(AGENT.getPrivate(), tapMsg), "tap_public_key_url", AGENT_URL,
                                    "tap_domain", DOMAIN, "tap_operation", "checkout", "tap_session_id", "tap-sess-9"),
                            "consumer_authorization", m(
                                    "ap2_mandate_type", "CartMandate", "ap2_user_signature", sign(USER.getPrivate(), canon(mandate)),
                                    "ap2_user_public_key_url", USER_URL, "ap2_mandate_body", mandate),
                            "session_binding", m(
                                    "session_protocol", "UCP", "session_id", ucpSession,
                                    "merchant_acceptance_signature", sign(MERCHANT.getPrivate(), ucpSession),
                                    "merchant_public_key_url", MERCHANT_URL, "session_state", "completed"),
                            "tool_invocation", m(
                                    "mcp_server_name", DOMAIN + "/webmcp", "mcp_tool_name", "add_to_cart",
                                    "mcp_arguments", m("sku", "sku_trail_shoe", "qty", 1)),
                            // extensions, not in AEP v1.0.1
                            "personal_agent", m(
                                    "pap_client_id", "https://agents.example/.well-known/client.json",
                                    "pap_user_id", "usr_opaque_91f3", "pap_session_id", "pap_sess_55",
                                    "pap_scopes", List.of("poppy:read", "poppy:write"),
                                    "pap_session_signature", sign(AGENT.getPrivate(), papMsg), "pap_public_key_url", AGENT_URL),
                            "agent_to_agent", m(
                                    "a2a_task_id", "task-8841", "a2a_peer", "merchant-agent." + DOMAIN,
                                    "a2a_message_hash", sha256("a2a-transcript")),
                            "http_payment", null, "raw_protocol_payload", "")), null);
                }
                case 4 -> chain.append("policy", "merchant", MERCHANT_ID, null, m(
                        "policy_version", "2026.11.30", "outcome", "approved", "escalated", false, "risk_score", 12,
                        "rules_triggered", List.of(), "evaluated_at", Instant.now().toString(),
                        "captured_at", Instant.now().toString(), "idempotency_key", "pol-001"), null);
                case 5 -> chain.append("cart", "agent", agent, "text_chat", m(
                        "cart_id", cartId, "confirmed", true,
                        "items", List.of(m("product_id", "sku_trail_shoe", "quantity", 1, "unit_price", 4999)),
                        "subtotal", 4999, "shipping", 500, "tax", 412, "discounts", 0, "total", total, "currency", "USD",
                        "shipping_address_hash", shipHash, "payment_method_token", "pm_tok_hpp_abc123",
                        "captured_at", Instant.now().toString(), "idempotency_key", "cart-001"), null);
                case 6 -> chain.append("authorization", "psp", "stripe:ch_3Abc", null, m(
                        "psp", "stripe", "charge_id", "ch_3Abc", "payment_method_token", "pm_tok_hpp_abc123",
                        "result", "approved", "amount", total, "currency", "USD", "network_transaction_id", "NTI9F3A21C07",
                        "card_brand", "visa", "card_last4", "4242", "three_ds_result", "authenticated", "three_ds_version", "2.2.0",
                        "authorized_at", Instant.now().toString(), "idempotency_key", "pi_3Abc"), null);
                case 7 -> chain.append("fulfillment", "fulfillment_provider", "ups", null, m(
                        "carrier", "ups", "tracking_number", "1Z999AA10123456784", "status", "delivered",
                        "delivery_address_hash", shipHash, "delivery_address_match", true,
                        "delivered_at", Instant.now().toString(), "idempotency_key", "ful-001"), null);
                default -> throw new IllegalStateException("chain is complete");
            };
        }

        /** Simulates an attacker with database access editing the cart total. */
        void tamper(boolean rehash) {
            if (backup != null) throw new IllegalStateException("already tampered; undo first");
            int idx = chain.artifacts.indexOf(find(chain.artifacts, "cart"));
            if (idx < 0) throw new IllegalStateException("no cart artifact yet");
            backup = chain.artifacts.get(idx);
            backupIdx = idx;
            chain.artifacts.set(idx, AepServer.tamper(chain.artifacts, idx, "total", 1L, rehash).get(idx));
        }

        void undo() {
            if (backup == null) throw new IllegalStateException("nothing to undo");
            chain.artifacts.set(backupIdx, backup);
            backup = null;
        }

        /** Demonstrates the seal: any non-fulfillment append after authorization is rejected. */
        void tryAppend(String type) {
            if (chain.sealedBundleHash == null) throw new IllegalStateException("chain is not sealed yet");
            chain.append(type, "agent", "probe", null, m(), null);
        }

        Map<String, Object> view() {
            var arts = chain.artifacts;
            var pub = serverKey.getPublic();
            var list = new ArrayList<Object>();
            for (int i = 0; i < arts.size(); i++) {
                var a = arts.get(i);
                var row = toMap(a);
                row.put("checks", m(
                        "link", Objects.equals(a.previousHash(), i == 0 ? null : arts.get(i - 1).currentHash()),
                        "hash", a.recompute().equals(a.currentHash()),
                        "sig", verifySig(pub, a.currentHash(), a.serverSig())));
                list.add(row);
            }
            var r = verify(arts, pub, chain.txnType, DOMAIN);
            return m("id", id, "sealed", chain.sealedBundleHash != null, "sealed_bundle_hash", chain.sealedBundleHash,
                    "total_steps", TOTAL_STEPS, "next_step", arts.size() < TOTAL_STEPS ? NEXT[arts.size()] : null,
                    "can_tamper", backup == null && find(arts, "cart") != null, "can_undo", backup != null,
                    "artifacts", list, "wrappers", wrappers(arts),
                    "verification", m("valid", r.valid(), "hash_chain_intact", r.hashChainIntact(),
                            "hashes_match", r.hashesMatch(), "signatures_valid", r.signaturesValid(),
                            "chain_complete", r.chainComplete(), "verified", r.verified(),
                            "strength_tier", r.strengthTier(), "errors", r.errors()));
        }
    }

    static Map<String, Object> toMap(Artifact a) {
        return m("seq", a.seq(), "artifact_type", a.type(), "actor_type", a.actorType(), "actor_id", a.actorId(),
                "interaction_channel", a.channel(), "payload", a.payload(), "metadata", a.metadata(),
                "previous_hash", a.previousHash(), "timestamp", a.timestamp(),
                "current_hash", a.currentHash(), "server_sig", a.serverSig());
    }

    /** Per-protocol verification results for the delegation artifact (null until it exists). */
    static Map<String, Object> wrappers(List<Artifact> arts) {
        var del = find(arts, "delegation");
        if (del == null) return null;
        var cart = find(arts, "cart");
        var pm = map(del.payload().get("protocol_metadata"));
        var id = map(pm.get("agent_identity"));
        var ap = map(pm.get("consumer_authorization"));
        var se = map(pm.get("session_binding"));
        var pa = map(pm.get("personal_agent"));
        boolean tap = verifySig(KEY_REGISTRY.get((String) id.get("tap_public_key_url")),
                id.get("tap_domain") + "|" + id.get("tap_session_id"), (String) id.get("tap_signature"))
                && DOMAIN.equals(id.get("tap_domain"));
        var mandate = map(ap.get("ap2_mandate_body"));
        boolean ap2 = verifySig(KEY_REGISTRY.get((String) ap.get("ap2_user_public_key_url")),
                canon(mandate), (String) ap.get("ap2_user_signature"))
                && (cart == null || n(mandate, "total") == n(cart.payload(), "total"));
        boolean ses = verifySig(KEY_REGISTRY.get((String) se.get("merchant_public_key_url")),
                (String) se.get("session_id"), (String) se.get("merchant_acceptance_signature"));
        boolean pap = verifySig(KEY_REGISTRY.get((String) pa.get("pap_public_key_url")),
                pa.get("pap_session_id") + "|" + pa.get("pap_user_id"), (String) pa.get("pap_session_signature"));
        return m("TAP", tap, "AP2", ap2, "UCP session", ses,
                "MCP", map(pm.get("tool_invocation")).get("mcp_tool_name") != null,
                "PAP", pap, "A2A", map(pm.get("agent_to_agent")).get("a2a_message_hash") != null);
    }

    // ------------------------------------------------------------------ HTTP
    static Map<String, String> query(String raw) {
        var out = new HashMap<String, String>();
        if (raw == null) return out;
        for (String kv : raw.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) out.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                    URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
        }
        return out;
    }

    static Object route(HttpExchange ex) {
        String method = ex.getRequestMethod(), path = ex.getRequestURI().getPath();
        var q = query(ex.getRequestURI().getRawQuery());
        String[] p = path.split("/");                       // "", "chains", id, action
        if (p.length < 2 || !p[1].equals("chains")) throw new NoSuchElementException("unknown path " + path);
        if (p.length == 2 && method.equals("POST")) {
            var s = new Session();
            SESSIONS.put(s.id, s);
            return s.view();
        }
        if (p.length < 3) throw new NoSuchElementException("missing chain id");
        Session s = SESSIONS.get(p[2]);
        if (s == null) throw new NoSuchElementException("no such chain " + p[2]);
        String act = p.length > 3 ? p[3] : "";
        switch (method + " " + act) {
            case "GET " -> { }
            case "POST next" -> s.next();
            case "POST run-all" -> { while (s.chain.artifacts.size() < TOTAL_STEPS) s.next(); }
            case "POST tamper" -> s.tamper("true".equals(q.get("rehash")));
            case "POST undo" -> s.undo();
            case "POST append" -> s.tryAppend(q.getOrDefault("type", "cart"));
            default -> throw new NoSuchElementException("unknown route " + method + " " + path);
        }
        return s.view();
    }

    static void handle(HttpExchange ex) throws IOException {
        var h = ex.getResponseHeaders();
        h.add("Access-Control-Allow-Origin", "*");
        h.add("Access-Control-Allow-Methods", "GET,POST,OPTIONS");
        h.add("Access-Control-Allow-Headers", "Content-Type");
        int status = 200;
        Object body = null;
        try {
            if (ex.getRequestMethod().equals("OPTIONS")) { ex.sendResponseHeaders(204, -1); ex.close(); return; }
            body = route(ex);
        } catch (NoSuchElementException e) {
            status = 404; body = m("error", e.getMessage());
        } catch (IllegalStateException | IllegalArgumentException e) {
            status = 409; body = m("error", e.getMessage());          // guard rejections surface as 409
        } catch (Exception e) {
            status = 500; body = m("error", String.valueOf(e));
        }
        byte[] out = canon(body).getBytes(StandardCharsets.UTF_8);
        h.set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, out.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(out); }
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        var srv = HttpServer.create(new InetSocketAddress(port), 0);
        srv.createContext("/", AepServer::handle);
        srv.start();
        System.out.println("AEP demo service on http://localhost:" + port + "  (POST /chains to start a transaction)");
    }
}

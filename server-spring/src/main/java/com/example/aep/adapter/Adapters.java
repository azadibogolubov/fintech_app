package com.example.aep.adapter;

import java.util.List;
import java.util.Map;

import com.example.aep.core.Crypto;
import static com.example.aep.core.Json.canon;
import static com.example.aep.core.Json.map;
import static com.example.aep.core.Json.n;

/** Demo-grade adapters. Each "verify" marks where a production implementation does real protocol validation. */
public final class Adapters {
    private Adapters() {}

    /** Visa Trusted Agent Protocol: signed agent identity bound to the merchant domain. */
    public static final class Tap extends BaseAdapter {
        public String protocol() { return "TAP"; }
        public String wrapperKey() { return "agent_identity"; }
        public Role role() { return Role.IDENTITY; }
        public int dominance() { return 2; }
        public boolean specDefined() { return true; }
        protected List<String> required() { return List.of("tap_signature", "tap_public_key_url", "tap_domain", "tap_session_id"); }

        public WrapperResult verify(Map<String, Object> w, VerifyContext c) {
            // production: validate RFC 9421 HTTP Message Signature components, key directory, expiry, nonce
            if (!c.merchantDomain().equals(w.get("tap_domain"))) return WrapperResult.fail("signature is for a different domain");
            boolean ok = Crypto.verify(c.trust().lookup((String) w.get("tap_public_key_url")),
                    w.get("tap_domain") + "|" + w.get("tap_session_id"), (String) w.get("tap_signature"));
            return ok ? WrapperResult.ok() : WrapperResult.fail("agent signature invalid");
        }
    }

    /** Google AP2: user-signed mandate, which must agree with the confirmed cart. */
    public static final class Ap2 extends BaseAdapter {
        public String protocol() { return "AP2"; }
        public String wrapperKey() { return "consumer_authorization"; }
        public Role role() { return Role.MANDATE; }
        public int dominance() { return 1; }
        public boolean specDefined() { return true; }
        protected List<String> required() { return List.of("ap2_user_signature", "ap2_user_public_key_url", "ap2_mandate_body"); }

        public WrapperResult verify(Map<String, Object> w, VerifyContext c) {
            var mandate = map(w.get("ap2_mandate_body"));
            if (!Crypto.verify(c.trust().lookup((String) w.get("ap2_user_public_key_url")), canon(mandate), (String) w.get("ap2_user_signature")))
                return WrapperResult.fail("user signature invalid");
            if (c.cartTotal() != null && n(mandate, "total") != c.cartTotal())
                return WrapperResult.fail("mandate total differs from cart total");
            return WrapperResult.ok();
        }
    }

    /** Checkout session binding: UCP or ACP, chosen at construction. Merchant acknowledgement is the evidence. */
    public static final class Session extends BaseAdapter {
        private final String protocol;
        public Session(String protocol) { this.protocol = protocol; }
        public String protocol() { return protocol; }
        @Override public String displayName() { return protocol + " session"; }
        public String wrapperKey() { return "session_binding"; }
        public Role role() { return Role.SESSION; }
        public int dominance() { return 3; }
        public boolean specDefined() { return true; }
        protected List<String> required() { return List.of("session_protocol", "session_id", "merchant_acceptance_signature", "merchant_public_key_url"); }

        public WrapperResult verify(Map<String, Object> w, VerifyContext c) {
            if (!protocol.equals(w.get("session_protocol"))) return WrapperResult.fail("unexpected session protocol");
            boolean ok = Crypto.verify(c.trust().lookup((String) w.get("merchant_public_key_url")),
                    (String) w.get("session_id"), (String) w.get("merchant_acceptance_signature"));
            return ok ? WrapperResult.ok() : WrapperResult.fail("merchant acceptance signature invalid");
        }
    }

    /** MCP tool calls. WebMCP calls are mapped here too (WebMCP has no AEP enum value; my inference). */
    public static final class Mcp extends BaseAdapter {
        public String protocol() { return "MCP"; }
        public String wrapperKey() { return "tool_invocation"; }
        public Role role() { return Role.TOOLS; }
        public int dominance() { return 4; }
        public boolean specDefined() { return true; }
        protected List<String> required() { return List.of("mcp_server_name", "mcp_tool_name"); }

        public WrapperResult verify(Map<String, Object> w, VerifyContext c) {
            // production: compare against the recorded request/response and hash the result
            return ((String) w.get("mcp_server_name")).startsWith(c.merchantDomain())
                    ? WrapperResult.ok() : WrapperResult.fail("tool server does not belong to the merchant domain");
        }
    }

    /** Sierra/Meta Personal Agent Protocol (Poppy, draft). Extension: not in AEP v1.0.1. */
    public static final class Pap extends BaseAdapter {
        public String protocol() { return "PAP"; }
        public String wrapperKey() { return "personal_agent"; }
        public Role role() { return Role.USER_SESSION; }
        public int dominance() { return 6; }
        public boolean specDefined() { return false; }
        protected List<String> required() {
            return List.of("pap_client_id", "pap_user_id", "pap_session_id", "pap_session_signature", "pap_public_key_url");
        }

        public WrapperResult verify(Map<String, Object> w, VerifyContext c) {
            // production: resolve the client metadata document, validate the Poppy-Session header and DPoP-bound token
            boolean ok = Crypto.verify(c.trust().lookup((String) w.get("pap_public_key_url")),
                    w.get("pap_session_id") + "|" + w.get("pap_user_id"), (String) w.get("pap_session_signature"));
            return ok ? WrapperResult.ok() : WrapperResult.fail("session signature invalid");
        }
    }

    /** Agent2Agent exchange between personal agent and merchant agent. Extension: not in AEP v1.0.1. */
    public static final class A2a extends BaseAdapter {
        public String protocol() { return "A2A"; }
        public String wrapperKey() { return "agent_to_agent"; }
        public Role role() { return Role.AGENT_MESSAGE; }
        public int dominance() { return 7; }
        public boolean specDefined() { return false; }
        protected List<String> required() { return List.of("a2a_task_id", "a2a_peer", "a2a_message_hash"); }

        public WrapperResult verify(Map<String, Object> w, VerifyContext c) {
            // production: recompute the hash from the stored transcript
            return String.valueOf(w.get("a2a_message_hash")).startsWith("sha256:")
                    ? WrapperResult.ok() : WrapperResult.fail("message hash malformed");
        }
    }
}

package com.example.aep.core;

import java.security.KeyPair;
import java.security.PublicKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.example.aep.core.Json.canon;
import static com.example.aep.core.Json.n;

/** Append-only chain writer. Enforces ordering, cart/authorization consistency, PAN and 3DS guards, and the seal. */
public final class EvidenceChain {
    private final String txnType;
    private final KeyPair serverKey;
    private final List<Artifact> artifacts = new ArrayList<>();
    private String sealedBundleHash;                 // set exactly once, at authorization

    public EvidenceChain(String txnType, KeyPair serverKey) { this.txnType = txnType; this.serverKey = serverKey; }

    public String txnType() { return txnType; }
    public PublicKey publicKey() { return serverKey.getPublic(); }
    public List<Artifact> artifacts() { return Collections.unmodifiableList(artifacts); }
    public String sealedBundleHash() { return sealedBundleHash; }
    public boolean sealed() { return sealedBundleHash != null; }

    public Artifact append(String type, String actorType, String actorId, String channel,
                           Map<String, Object> payload, Map<String, Object> metadata) {
        if (sealed() && !type.equals("fulfillment"))
            throw new IllegalStateException("chain is sealed; only fulfillment may be appended");
        validate(type, payload);

        String prev = artifacts.isEmpty() ? null : artifacts.get(artifacts.size() - 1).currentHash();
        String ts = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        String h = Artifact.hash(type, actorType, actorId, channel, payload, metadata, prev, ts);
        var a = new Artifact(artifacts.size() + 1, type, actorType, actorId, channel, payload, metadata,
                prev, ts, h, Crypto.sign(serverKey.getPrivate(), h));
        artifacts.add(a);
        if (type.equals("authorization")) sealedBundleHash = h;
        return a;
    }

    private void validate(String type, Map<String, Object> p) {
        if (type.equals("cart")) {
            long calc = n(p, "subtotal") + n(p, "shipping") + n(p, "tax") - n(p, "discounts");
            if (calc != n(p, "total")) throw new IllegalArgumentException("cart total integrity check failed");
        }
        if (type.equals("authorization")) {
            var policy = find("policy");
            if (policy == null) throw new IllegalStateException("policy artifact required before authorization");
            if (!"approved".equals(policy.payload().get("outcome")))
                throw new IllegalStateException("policy outcome is not approved");
            var cart = find("cart");
            if (cart == null || n(p, "amount") != n(cart.payload(), "total"))
                throw new IllegalStateException("authorization.amount must equal cart.total");
            if (containsPan(p)) throw new IllegalArgumentException("PAN-like value rejected (PCI-DSS)");
            if ("approved".equals(p.get("result")) && "failed".equals(p.get("three_ds_result")))
                throw new IllegalArgumentException("approved authorization with failed 3DS");
        }
    }

    private Artifact find(String type) { return artifacts.stream().filter(a -> a.type().equals(type)).findFirst().orElse(null); }

    /** Demo only: simulates an attacker with database write access. A real store is append-only. */
    public void replaceForDemo(int index, Artifact a) { artifacts.set(index, a); }

    // ---- PCI guard: Luhn scan over 13-19 digit runs
    private static final Pattern PAN = Pattern.compile("\\b(?:\\d[ -]?){13,19}\\b");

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
}

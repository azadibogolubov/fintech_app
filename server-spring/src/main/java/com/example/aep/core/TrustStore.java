package com.example.aep.core;

import java.security.KeyPair;
import java.security.PublicKey;
import java.util.HashMap;
import java.util.Map;

/** Demo stand-in for JWKS / DID lookups: key URL to public key, plus the demo parties' private keys. */
public final class TrustStore {
    public static final String AGENT_URL = "https://agents.example/jwks";
    public static final String USER_URL = "did:example:user-123";
    public static final String MERCHANT_URL = "https://shop.example.com/jwks";

    public final KeyPair agent = Crypto.newKey(), user = Crypto.newKey(), merchant = Crypto.newKey();
    private final Map<String, PublicKey> registry = new HashMap<>();

    public TrustStore() {
        registry.put(AGENT_URL, agent.getPublic());
        registry.put(USER_URL, user.getPublic());
        registry.put(MERCHANT_URL, merchant.getPublic());
    }

    public PublicKey lookup(String url) { return registry.get(url); }
}

package com.example.aep.adapter;

import com.example.aep.core.TrustStore;

import java.util.Map;

/**
 * One adapter per agentic protocol. It normalizes what was observed on the wire into the wrapper stored in the
 * delegation artifact, and later re-verifies that wrapper. Adapters never sign evidence themselves: signatures
 * come from the protocol's own parties (agent, user, merchant); only the chain's server key signs artifacts.
 */
public interface ProtocolAdapter {
    /** What a wrapper contributes to the evidence-strength tier. */
    enum Role { IDENTITY, MANDATE, SESSION, TOOLS, USER_SESSION, AGENT_MESSAGE }

    /** Raw interaction facts handed to adapters. observed.get(sourceKey()) holds this protocol's raw evidence. */
    record CaptureContext(String merchantDomain, String cartId, long cartTotal, String currency, Map<String, Object> observed) {}

    record VerifyContext(TrustStore trust, String merchantDomain, Long cartTotal) {}

    record WrapperResult(boolean verified, String detail) {
        public static WrapperResult ok() { return new WrapperResult(true, "ok"); }
        public static WrapperResult fail(String why) { return new WrapperResult(false, why); }
    }

    String protocol();                 // "TAP", "AP2", "UCP", "ACP", "MCP", "PAP", "A2A"
    String displayName();              // label in verification output
    String sourceKey();                // key in CaptureContext.observed
    String wrapperKey();               // key inside protocol_metadata
    Role role();
    int dominance();                   // lower wins when picking the dominant protocol (illustrative; check spec 3.9)
    boolean specDefined();             // false for extensions that are not in AEP v1.0.1

    /** Returns the wrapper, or null when this protocol was not involved. Throws IllegalArgumentException if malformed. */
    Map<String, Object> capture(CaptureContext ctx);

    WrapperResult verify(Map<String, Object> wrapper, VerifyContext ctx);
}

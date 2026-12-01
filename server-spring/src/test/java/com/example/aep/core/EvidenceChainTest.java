package com.example.aep.core;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EvidenceChainTest {
    private TrustStore trust;
    private EvidenceChain chain;
    private DemoScenario scenario;
    private ChainVerifier verifier;

    @BeforeEach
    void setUp() {
        trust = new TrustStore();
        chain = new EvidenceChain("ai_referral_agent_session", Crypto.newKey());
        scenario = new DemoScenario(trust);
        verifier = new ChainVerifier(trust);
    }

    private void runAll() { while (chain.artifacts().size() < DemoScenario.TOTAL_STEPS) scenario.next(chain); }

    private ChainVerifier.Report verify() {
        return verifier.verify(chain.artifacts(), chain.publicKey(), chain.txnType(), DemoScenario.DOMAIN);
    }

    @Test
    void fullFlowIsValidAndSealed() {
        runAll();
        var r = verify();
        assertTrue(r.valid());
        assertTrue(r.chainComplete());
        assertEquals("S", r.strengthTier());
        assertTrue(chain.sealed());
    }

    @Test
    void writeAfterSealIsRejectedButFulfillmentIsAllowed() {
        for (int i = 0; i < 7; i++) scenario.next(chain);            // up to and including authorization
        assertTrue(chain.sealed());
        assertThrows(IllegalStateException.class, () -> chain.append("cart", "agent", "x", null, Json.m(), null));
        scenario.next(chain);                                         // fulfillment still appends
        assertEquals(8, chain.artifacts().size());
    }

    @Test
    void editingWithoutRehashFailsHashCheck() {
        runAll();
        int idx = 5;
        chain.replaceForDemo(idx, chain.artifacts().get(idx).tampered("total", 1L, false));
        var r = verify();
        assertFalse(r.valid());
        assertFalse(r.hashesMatch());
        assertEquals("B", r.strengthTier());                          // AP2 mandate no longer matches the cart
    }

    @Test
    void editingWithRehashBreaksSignatureAndLink() {
        runAll();
        int idx = 5;
        chain.replaceForDemo(idx, chain.artifacts().get(idx).tampered("total", 1L, true));
        var r = verify();
        assertFalse(r.valid());
        assertTrue(r.hashesMatch());
        assertFalse(r.signaturesValid());
        assertFalse(r.hashChainIntact());
    }

    @Test
    void authorizationRequiresApprovedPolicyAndMatchingAmount() {
        for (int i = 0; i < 4; i++) scenario.next(chain);             // through delegation, no policy yet
        assertThrows(IllegalStateException.class,
                () -> chain.append("authorization", "psp", "x", null, Json.m("amount", 5911L, "result", "approved"), null));
    }

    @Test
    void panLikeValuesAreRejected() {
        assertTrue(EvidenceChain.containsPan(Json.m("note", "4242 4242 4242 4242")));
        assertFalse(EvidenceChain.containsPan(Json.m("card_last4", "4242", "id", "NTI9F3A21C07")));
    }
}

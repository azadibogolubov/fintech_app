package com.example.aep.store;

import com.example.aep.core.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SqliteEvidenceStoreTest {
    @TempDir Path dir;
    private TrustStore trust;
    private EvidenceChain chain;
    private SqliteEvidenceStore store;

    @BeforeEach
    void setUp() {
        trust = new TrustStore();
        chain = new EvidenceChain("ai_referral_agent_session", Crypto.newKey());
        store = new SqliteEvidenceStore(dir.resolve("ledger.db"));
        store.registerChain("c1", chain.txnType(), chain.publicKey());
    }

    private void persist(int upTo) {
        var scenario = new DemoScenario(trust);
        while (chain.artifacts().size() < upTo) store.append("c1", scenario.next(chain));
    }

    @Test
    void storedChainRoundTripsAndStillVerifies() {
        persist(DemoScenario.TOTAL_STEPS);
        var rows = store.load("c1");
        var r = new ChainVerifier(trust).verify(rows, store.serverPublicKey("c1"), chain.txnType(), DemoScenario.DOMAIN);
        assertTrue(r.valid());
        assertTrue(r.chainComplete());
        var s = store.summaries().get(0);
        assertEquals(8, s.artifactCount());
        assertEquals("fulfillment", s.lastArtifactType());
        assertNotNull(s.sealedBundleHash());
    }

    @Test
    void databaseRefusesRawUpdates() {
        persist(6);
        var e = assertThrows(IllegalStateException.class, () -> store.attemptUpdateForDemo("c1"));
        assertTrue(e.getMessage().contains("append-only"));
    }

    @Test
    void databaseRefusesOutOfOrderAppends() {
        persist(DemoScenario.TOTAL_STEPS);
        var fresh = new SqliteEvidenceStore(dir.resolve("other.db"));
        fresh.registerChain("c2", chain.txnType(), chain.publicKey());
        assertThrows(IllegalStateException.class, () -> fresh.append("c2", chain.artifacts().get(2)));   // seq 3 first
    }

    @Test
    void databaseRefusesNonFulfillmentWritesAfterSeal() {
        persist(7);                                                      // through authorization
        var a7 = chain.artifacts().get(6);
        var bogus = new Artifact(8, "cart", a7.actorType(), a7.actorId(), null, Map.of(), null,
                a7.currentHash(), "t", "sha256:bogus", "sig");
        assertThrows(IllegalStateException.class, () -> store.append("c1", bogus));
    }
}

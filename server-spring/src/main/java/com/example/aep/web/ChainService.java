package com.example.aep.web;

import com.example.aep.core.*;
import com.example.aep.store.EvidenceStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static com.example.aep.core.Json.m;

/** In-memory demo transactions. Each chain has its own server key; the party keys are shared. */
@Service
public class ChainService {
    private static class Demo {
        final String id = UUID.randomUUID().toString().substring(0, 8);
        final EvidenceChain chain;
        final DemoScenario scenario;
        Artifact backup;
        int backupIdx = -1;
        Demo(TrustStore trust) {
            this.chain = new EvidenceChain("ai_referral_agent_session", Crypto.newKey());
            this.scenario = new DemoScenario(trust);
        }
    }

    private final TrustStore trust = new TrustStore();
    private final ChainVerifier verifier = new ChainVerifier(trust);
    private final ConcurrentHashMap<String, Demo> demos = new ConcurrentHashMap<>();
    private final EvidenceStore store;

    public ChainService(EvidenceStore store) { this.store = store; }

    public ChainView create() {
        var d = new Demo(trust);
        store.registerChain(d.id, d.chain.txnType(), d.chain.publicKey());
        demos.put(d.id, d);
        return view(d);
    }

    public ChainView get(String id) { return view(find(id)); }

    public ChainView next(String id) {
        var d = find(id);
        synchronized (d) { store.append(d.id, d.scenario.next(d.chain)); return view(d); }
    }

    public ChainView runAll(String id) {
        var d = find(id);
        synchronized (d) {
            while (d.chain.artifacts().size() < DemoScenario.TOTAL_STEPS) store.append(d.id, d.scenario.next(d.chain));
            return view(d);
        }
    }

    /** Simulates an attacker editing the cart total in storage. */
    public ChainView tamper(String id, boolean rehash) {
        var d = find(id);
        synchronized (d) {
            if (d.backup != null) throw new IllegalStateException("already tampered; undo first");
            int idx = -1;
            var arts = d.chain.artifacts();
            for (int i = 0; i < arts.size(); i++) if (arts.get(i).type().equals("cart")) idx = i;
            if (idx < 0) throw new IllegalStateException("no cart artifact yet");
            d.backup = arts.get(idx);
            d.backupIdx = idx;
            d.chain.replaceForDemo(idx, arts.get(idx).tampered("total", 1L, rehash));
            return view(d);
        }
    }

    public ChainView undo(String id) {
        var d = find(id);
        synchronized (d) {
            if (d.backup == null) throw new IllegalStateException("nothing to undo");
            d.chain.replaceForDemo(d.backupIdx, d.backup);
            d.backup = null;
            return view(d);
        }
    }

    /** Demonstrates the seal: any non-fulfillment write after authorization is rejected. */
    public ChainView probeAfterSeal(String id, String type) {
        var d = find(id);
        synchronized (d) {
            if (!d.chain.sealed()) throw new IllegalStateException("chain is not sealed yet");
            d.chain.append(type, "agent", "probe", null, m(), null);
            return view(d);
        }
    }

    private Demo find(String id) {
        var d = demos.get(id);
        if (d == null) throw new NoSuchElementException("no such chain " + id);
        return d;
    }

    private ChainView view(Demo d) {
        var arts = d.chain.artifacts();
        var pub = d.chain.publicKey();
        var checks = verifier.checks(arts, pub);
        var rows = rowsOf(arts, checks);
        var r = verifier.verify(arts, pub, d.chain.txnType(), DemoScenario.DOMAIN);
        boolean hasCart = arts.stream().anyMatch(a -> a.type().equals("cart"));
        return new ChainView(d.id, d.chain.sealed(), d.chain.sealedBundleHash(), DemoScenario.TOTAL_STEPS,
                arts.size() < DemoScenario.TOTAL_STEPS ? DemoScenario.STEPS[arts.size()] : null,
                d.backup == null && hasCart, d.backup != null, rows, verifier.wrappers(arts, DemoScenario.DOMAIN),
                new ChainView.VerificationView(r.valid(), r.hashChainIntact(), r.hashesMatch(), r.signaturesValid(),
                        r.chainComplete(), r.verified(), r.strengthTier(), r.errors()));
    }

    private static List<ChainView.ArtifactView> rowsOf(List<Artifact> arts, List<ChainVerifier.Checks> checks) {
        var rows = new ArrayList<ChainView.ArtifactView>();
        for (int i = 0; i < arts.size(); i++) {
            var a = arts.get(i);
            rows.add(new ChainView.ArtifactView(a.seq(), a.type(), a.actorType(), a.actorId(), a.channel(), a.payload(),
                    a.metadata(), a.previousHash(), a.timestamp(), a.currentHash(), a.serverSig(), checks.get(i)));
        }
        return rows;
    }

    // ---- ledger reads: what the append-only database holds, verified independently of the live in-memory chain
    public List<EvidenceStore.TransactionSummary> ledgerSummaries() { return store.summaries(); }

    public LedgerView ledger(String id) {
        var rows = store.load(id);
        var pub = store.serverPublicKey(id);
        var r = verifier.verify(rows, pub, "ai_referral_agent_session", DemoScenario.DOMAIN);
        var live = demos.get(id);
        boolean same = live != null && live.chain.artifacts().stream().map(Artifact::currentHash).toList()
                .equals(rows.stream().map(Artifact::currentHash).toList());
        String sealed = rows.stream().filter(a -> a.type().equals("authorization")).map(Artifact::currentHash).findFirst().orElse(null);
        return new LedgerView(id, same, sealed,
                new ChainView.VerificationView(r.valid(), r.hashChainIntact(), r.hashesMatch(), r.signaturesValid(),
                        r.chainComplete(), r.verified(), r.strengthTier(), r.errors()),
                rowsOf(rows, verifier.checks(rows, pub)));
    }

    /** Raw SQL UPDATE against the ledger. The database refuses it; the message is surfaced as a 409. */
    public void attemptLedgerUpdate(String id) { find(id); store.attemptUpdateForDemo(id); }
}

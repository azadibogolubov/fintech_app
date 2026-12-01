package com.example.aep.core;

import com.example.aep.adapter.DelegationAssembler;
import com.example.aep.adapter.ProtocolAdapter;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.*;

import static com.example.aep.core.Json.*;

/** Recomputes hashes, checks links and signatures, and verifies the protocol wrappers in the delegation artifact. */
public final class ChainVerifier {
    public record Checks(boolean link, boolean hash, boolean sig) {}
    public record Report(boolean valid, boolean hashChainIntact, boolean hashesMatch, boolean signaturesValid,
                         boolean chainComplete, int verified, String strengthTier, List<String> errors) {}

    private final TrustStore trust;
    private final DelegationAssembler assembler = DelegationAssembler.standard("UCP");

    public ChainVerifier(TrustStore trust) { this.trust = trust; }

    private static Artifact find(List<Artifact> arts, String type) {
        return arts.stream().filter(a -> a.type().equals(type)).findFirst().orElse(null);
    }

    public List<Checks> checks(List<Artifact> arts, PublicKey serverPub) {
        var out = new ArrayList<Checks>();
        for (int i = 0; i < arts.size(); i++) {
            var a = arts.get(i);
            String expectedPrev = i == 0 ? null : arts.get(i - 1).currentHash();
            out.add(new Checks(Objects.equals(a.previousHash(), expectedPrev),
                    MessageDigest.isEqual(a.recompute().getBytes(StandardCharsets.UTF_8), a.currentHash().getBytes(StandardCharsets.UTF_8)),
                    Crypto.verify(serverPub, a.currentHash(), a.serverSig())));
        }
        return out;
    }

    public Report verify(List<Artifact> arts, PublicKey serverPub, String txnType, String merchantDomain) {
        var errs = new ArrayList<String>();
        boolean linkOk = true, hashOk = true, sigOk = true;
        int good = 0;
        var cs = checks(arts, serverPub);
        for (int i = 0; i < arts.size(); i++) {
            var a = arts.get(i); var c = cs.get(i);
            if (!c.link()) { linkOk = false; errs.add("seq " + a.seq() + " (" + a.type() + "): previous_hash does not match predecessor"); }
            if (!c.hash()) { hashOk = false; errs.add("seq " + a.seq() + " (" + a.type() + "): recomputed hash != stored current_hash"); }
            if (!c.sig()) { sigOk = false; errs.add("seq " + a.seq() + " (" + a.type() + "): bad Ed25519 server signature"); }
            if (c.link() && c.hash() && c.sig()) good++;
        }

        var del = find(arts, "delegation");
        String tier = "D";
        var dv = delegation(arts, merchantDomain);
        if (dv != null) {
            dv.results().forEach((name, r) -> { if (!r.verified()) errs.add(name + " failed verification: " + r.detail()); });
            tier = dv.strengthTier();
        }
        // SPEC NOTE: the spec's counts (7 / 5) ignore the delegation artifact; add 1 when present.
        int expected = (txnType.startsWith("ai_referral") ? 7 : 5) + (del != null ? 1 : 0);
        return new Report(linkOk && hashOk && sigOk && errs.isEmpty(), linkOk, hashOk, sigOk,
                arts.size() == expected, good, tier, errs);
    }

    private DelegationAssembler.Verification delegation(List<Artifact> arts, String merchantDomain) {
        var del = find(arts, "delegation");
        if (del == null) return null;
        var cart = find(arts, "cart");
        Long total = cart == null ? null : n(cart.payload(), "total");
        return assembler.verify(map(del.payload().get("protocol_metadata")),
                new ProtocolAdapter.VerifyContext(trust, merchantDomain, total));
    }

    /** Per-protocol results from the delegation artifact; null until it exists. PAP and A2A are demo extensions. */
    public Map<String, Boolean> wrappers(List<Artifact> arts, String merchantDomain) {
        var dv = delegation(arts, merchantDomain);
        if (dv == null) return null;
        var out = new LinkedHashMap<String, Boolean>();
        dv.results().forEach((name, r) -> out.put(name, r.verified()));
        return out;
    }
}

package com.example.aep.web;

import java.util.List;

/** What the append-only database holds for one chain, verified on its own. */
public record LedgerView(String chainId, boolean liveMatchesLedger, String sealedBundleHash,
                         ChainView.VerificationView verification, List<ChainView.ArtifactView> artifacts) {}

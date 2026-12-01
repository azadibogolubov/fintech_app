package com.example.aep.web;

import com.example.aep.core.ChainVerifier.Checks;

import java.util.List;
import java.util.Map;

/** API response shapes. spring.jackson.property-naming-strategy=SNAKE_CASE turns these into the JSON the UI expects. */
public record ChainView(String id, boolean sealed, String sealedBundleHash, int totalSteps, String nextStep,
                        boolean canTamper, boolean canUndo, List<ArtifactView> artifacts,
                        Map<String, Boolean> wrappers, VerificationView verification) {

    public record ArtifactView(int seq, String artifactType, String actorType, String actorId, String interactionChannel,
                               Map<String, Object> payload, Map<String, Object> metadata, String previousHash,
                               String timestamp, String currentHash, String serverSig, Checks checks) {}

    public record VerificationView(boolean valid, boolean hashChainIntact, boolean hashesMatch, boolean signaturesValid,
                                   boolean chainComplete, int verified, String strengthTier, List<String> errors) {}
}

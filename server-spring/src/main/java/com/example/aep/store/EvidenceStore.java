package com.example.aep.store;

import com.example.aep.core.Artifact;

import java.security.PublicKey;
import java.util.List;

/** Append-only ledger of transactions. There is deliberately no update or delete method. */
public interface EvidenceStore {
    record TransactionSummary(String chainId, String txnType, String createdAt, int artifactCount,
                              String lastArtifactType, String sealedBundleHash) {}

    void registerChain(String chainId, String txnType, PublicKey serverPublicKey);

    /** Appends one artifact (and the seal row, when it is the authorization) in a single transaction. */
    void append(String chainId, Artifact artifact);

    List<Artifact> load(String chainId);

    PublicKey serverPublicKey(String chainId);

    List<TransactionSummary> summaries();

    /** DEMO ONLY: issues a raw UPDATE so you can watch the database refuse it. Always throws. */
    void attemptUpdateForDemo(String chainId);
}

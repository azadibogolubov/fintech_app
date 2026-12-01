package com.example.aep.core;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.example.aep.core.Json.canon;
import static com.example.aep.core.Json.m;

/** One evidence record. previous_hash is part of the hash input (AEP Appendix B). */
public record Artifact(int seq, String type, String actorType, String actorId, String channel,
                       Map<String, Object> payload, Map<String, Object> metadata,
                       String previousHash, String timestamp, String currentHash, String serverSig) {

    public static String hash(String type, String actorType, String actorId, String channel,
                              Map<String, Object> payload, Map<String, Object> metadata,
                              String prev, String ts) {
        return Crypto.sha256(canon(m(
                "actor_id", actorId, "actor_type", actorType, "artifact_type", type,
                "interaction_channel", channel, "metadata", metadata, "payload", payload,
                "previous_hash", prev, "timestamp", ts)));
    }

    public String recompute() { return hash(type, actorType, actorId, channel, payload, metadata, previousHash, timestamp); }

    /** Demo only: a copy with one payload field changed, optionally with the hash recomputed (signature kept). */
    public Artifact tampered(String key, Object value, boolean rehash) {
        var p = new LinkedHashMap<>(payload);
        p.put(key, value);
        String h = rehash ? hash(type, actorType, actorId, channel, p, metadata, previousHash, timestamp) : currentHash;
        return new Artifact(seq, type, actorType, actorId, channel, p, metadata, previousHash, timestamp, h, serverSig);
    }
}

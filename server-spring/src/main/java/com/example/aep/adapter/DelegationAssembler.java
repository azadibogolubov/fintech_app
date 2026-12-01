package com.example.aep.adapter;

import com.example.aep.adapter.ProtocolAdapter.*;

import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.example.aep.core.Json.m;
import static com.example.aep.core.Json.map;

/** Runs every adapter to build protocol_metadata for the delegation artifact, and verifies it later. */
public final class DelegationAssembler {
    public record Verification(Map<String, WrapperResult> results, String strengthTier) {}

    private final List<ProtocolAdapter> adapters;

    public DelegationAssembler(List<ProtocolAdapter> adapters) { this.adapters = List.copyOf(adapters); }

    /** All demo adapters; sessionProtocol is "UCP" or "ACP". */
    public static DelegationAssembler standard(String sessionProtocol) {
        return new DelegationAssembler(List.of(new Adapters.Tap(), new Adapters.Ap2(), new Adapters.Session(sessionProtocol),
                new Adapters.Mcp(), new Adapters.Pap(), new Adapters.A2a()));
    }

    public Map<String, Object> assemble(CaptureContext ctx) {
        var wrappers = new LinkedHashMap<String, Object>();
        ProtocolAdapter dominant = null;
        for (var a : adapters) {
            var w = a.capture(ctx);                           // null when the protocol was not involved
            wrappers.put(a.wrapperKey(), w);
            if (w != null && a.specDefined() && (dominant == null || a.dominance() < dominant.dominance())) dominant = a;
        }
        var out = m("protocol", dominant == null ? "GENERIC" : dominant.protocol(),
                "protocol_version", "0.1", "captured_at", Instant.now().toString());
        out.putAll(wrappers);
        out.put("http_payment", null);
        out.put("raw_protocol_payload", "");
        return out;
    }

    public Verification verify(Map<String, Object> protocolMetadata, VerifyContext ctx) {
        var results = new LinkedHashMap<String, WrapperResult>();
        var byRole = new EnumMap<Role, Boolean>(Role.class);
        for (var a : adapters) {
            Object w = protocolMetadata.get(a.wrapperKey());
            if (w == null) continue;
            WrapperResult r;
            try { r = a.verify(map(w), ctx); }
            catch (RuntimeException e) { r = WrapperResult.fail("malformed wrapper: " + e); }
            results.put(a.displayName(), r);
            byRole.put(a.role(), r.verified());
        }
        boolean tap = byRole.getOrDefault(Role.IDENTITY, false), ap2 = byRole.getOrDefault(Role.MANDATE, false),
                ses = byRole.getOrDefault(Role.SESSION, false);
        String tier = tap && ap2 && ses ? "S" : ap2 && ses ? "A" : tap && ses ? "B" : ses ? "C" : "D";
        return new Verification(results, tier);
    }
}

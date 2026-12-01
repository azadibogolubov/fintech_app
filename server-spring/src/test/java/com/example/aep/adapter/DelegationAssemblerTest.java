package com.example.aep.adapter;

import com.example.aep.adapter.ProtocolAdapter.*;
import com.example.aep.core.TrustStore;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.example.aep.core.Json.m;
import static org.junit.jupiter.api.Assertions.*;

class DelegationAssemblerTest {
    private final TrustStore trust = new TrustStore();
    private final DelegationAssembler assembler = DelegationAssembler.standard("UCP");
    private final String domain = "shop.example.com";

    private Map<String, Object> observed() { return new SimulatedParties(trust).observe("cart_1", 5911L, domain); }

    @Test
    void roundTripVerifiesEveryProtocol() {
        var md = assembler.assemble(new CaptureContext(domain, "cart_1", 5911L, "USD", observed()));
        assertEquals("AP2", md.get("protocol"));                       // AP2 outranks TAP, UCP, MCP
        var v = assembler.verify(md, new VerifyContext(trust, domain, 5911L));
        assertEquals(6, v.results().size());
        assertTrue(v.results().values().stream().allMatch(WrapperResult::verified));
        assertEquals("S", v.strengthTier());
    }

    @Test
    void mandateThatDisagreesWithCartFailsAp2Only() {
        var md = assembler.assemble(new CaptureContext(domain, "cart_1", 5911L, "USD", observed()));
        var v = assembler.verify(md, new VerifyContext(trust, domain, 1L));
        assertFalse(v.results().get("AP2").verified());
        assertTrue(v.results().get("TAP").verified());
        assertEquals("B", v.strengthTier());
    }

    @Test
    void capturingMalformedEvidenceFailsFast() {
        var obs = new LinkedHashMap<>(observed());
        obs.put("TAP", m("tap_domain", domain));                       // signature and key URL missing
        assertThrows(IllegalArgumentException.class,
                () -> assembler.assemble(new CaptureContext(domain, "cart_1", 5911L, "USD", obs)));
    }

    @Test
    void extensionsAloneDoNotMakeADominantProtocol() {
        var all = observed();
        var obs = m("PAP", all.get("PAP"), "A2A", all.get("A2A"));
        var md = assembler.assemble(new CaptureContext(domain, "cart_1", 5911L, "USD", obs));
        assertEquals("GENERIC", md.get("protocol"));
        assertEquals("D", assembler.verify(md, new VerifyContext(trust, domain, 5911L)).strengthTier());
    }

    @Test
    void absentProtocolsAreSimplySkipped() {
        var all = observed();
        var obs = m("UCP", all.get("UCP"));
        var md = assembler.assemble(new CaptureContext(domain, "cart_1", 5911L, "USD", obs));
        var v = assembler.verify(md, new VerifyContext(trust, domain, 5911L));
        assertEquals(1, v.results().size());
        assertEquals("C", v.strengthTier());
    }
}

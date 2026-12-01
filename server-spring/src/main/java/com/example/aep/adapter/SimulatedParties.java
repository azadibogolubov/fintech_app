package com.example.aep.adapter;

import com.example.aep.core.TrustStore;

import java.util.List;
import java.util.Map;

import static com.example.aep.core.Crypto.sha256;
import static com.example.aep.core.Crypto.sign;
import static com.example.aep.core.Json.canon;
import static com.example.aep.core.Json.m;

/** DEMO ONLY: plays the agent, user and merchant so there is raw protocol evidence to capture. */
public final class SimulatedParties {
    private final TrustStore trust;

    public SimulatedParties(TrustStore trust) { this.trust = trust; }

    public Map<String, Object> observe(String cartId, long total, String domain) {
        var mandate = m("cart_id", cartId, "total", total, "currency", "USD");
        String ucpSession = "ucp_sess_77", papMsg = "pap_sess_55|usr_opaque_91f3";
        return m(
                "TAP", m("tap_signature", sign(trust.agent.getPrivate(), domain + "|tap-sess-9"),
                        "tap_public_key_url", TrustStore.AGENT_URL, "tap_domain", domain,
                        "tap_operation", "checkout", "tap_session_id", "tap-sess-9"),
                "AP2", m("ap2_mandate_type", "CartMandate", "ap2_mandate_body", mandate,
                        "ap2_user_signature", sign(trust.user.getPrivate(), canon(mandate)),
                        "ap2_user_public_key_url", TrustStore.USER_URL),
                "UCP", m("session_protocol", "UCP", "session_id", ucpSession,
                        "merchant_acceptance_signature", sign(trust.merchant.getPrivate(), ucpSession),
                        "merchant_public_key_url", TrustStore.MERCHANT_URL, "session_state", "completed"),
                "MCP", m("mcp_server_name", domain + "/webmcp", "mcp_tool_name", "add_to_cart",
                        "mcp_arguments", m("sku", "sku_trail_shoe", "qty", 1)),
                "PAP", m("pap_client_id", "https://agents.example/.well-known/client.json",
                        "pap_user_id", "usr_opaque_91f3", "pap_session_id", "pap_sess_55",
                        "pap_scopes", List.of("poppy:read", "poppy:write"),
                        "pap_session_signature", sign(trust.agent.getPrivate(), papMsg),
                        "pap_public_key_url", TrustStore.AGENT_URL),
                "A2A", m("a2a_task_id", "task-8841", "a2a_peer", "merchant-agent." + domain,
                        "a2a_message_hash", sha256("a2a-transcript")));
    }
}

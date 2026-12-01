package com.example.aep.core;

import com.example.aep.adapter.DelegationAssembler;
import com.example.aep.adapter.ProtocolAdapter;
import com.example.aep.adapter.SimulatedParties;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.example.aep.core.Crypto.hmac;
import static com.example.aep.core.Crypto.sha256;
import static com.example.aep.core.Json.m;

/** Builds the eight demo artifacts for one agent-session purchase. Replace with real protocol adapters. */
public final class DemoScenario {
    public static final String DOMAIN = "shop.example.com", MERCHANT_ID = "merch_42", SALT = "per-merchant-salt";
    public static final String[] STEPS = {"discovery", "referral", "intent", "delegation", "policy", "cart", "authorization", "fulfillment"};
    public static final int TOTAL_STEPS = STEPS.length;

    private final SimulatedParties parties;
    private final DelegationAssembler assembler = DelegationAssembler.standard("UCP");
    private final String cartId = "cart_" + UUID.randomUUID().toString().substring(0, 8);
    private final String user = hmac(SALT, "user-123");
    private final String shipHash = sha256("12 Peachtree St|Atlanta|GA|30303" + SALT);
    private final long total = 4999 + 500 + 412;          // minor units

    public DemoScenario(TrustStore trust) { this.parties = new SimulatedParties(trust); }

    private static String now() { return Instant.now().toString(); }

    /** Appends the next artifact of the scenario to the chain. */
    public Artifact next(EvidenceChain chain) {
        String agent = "shopper-agent:1.2";
        return switch (chain.artifacts().size()) {
            case 0 -> chain.append("discovery", "agent", "gemini", null, m(
                    "platform", "gemini", "attribution_method", "referral_param", "attribution_confidence", "high",
                    "product_url_cited", "https://shop.example.com/p/trail-shoe",
                    "captured_at", now(), "idempotency_key", "disc-001"), null);
            case 1 -> chain.append("referral", "user", user, null, m(
                    "referrer_domain", "gemini.google.com", "consumer_ip_hash", hmac(SALT, "203.0.113.7"),
                    "consumer_ip_country", "US", "consent_gpc", false,
                    "captured_at", now(), "idempotency_key", "ref-001"),
                    m("merchant_id", MERCHANT_ID, "session_id_hash", hmac(SALT, "sess-token-abc")));
            case 2 -> chain.append("intent", "agent", agent, "text_chat", m(
                    "product_id", "sku_trail_shoe", "product_name", "Trail Shoe", "quantity", 1,
                    "unit_price", 4999, "currency", "USD", "captured_at", now(), "idempotency_key", "int-001"), null);
            case 3 -> {
                var observed = parties.observe(cartId, total, DOMAIN);          // raw evidence from the protocol parties
                var ctx = new ProtocolAdapter.CaptureContext(DOMAIN, cartId, total, "USD", observed);
                yield chain.append("delegation", "agent", agent, "text_chat",
                        m("protocol_metadata", assembler.assemble(ctx)), null);
            }
            case 4 -> chain.append("policy", "merchant", MERCHANT_ID, null, m(
                    "policy_version", "2026.11.30", "outcome", "approved", "escalated", false, "risk_score", 12,
                    "rules_triggered", List.of(), "evaluated_at", now(),
                    "captured_at", now(), "idempotency_key", "pol-001"), null);
            case 5 -> chain.append("cart", "agent", agent, "text_chat", m(
                    "cart_id", cartId, "confirmed", true,
                    "items", List.of(m("product_id", "sku_trail_shoe", "quantity", 1, "unit_price", 4999)),
                    "subtotal", 4999, "shipping", 500, "tax", 412, "discounts", 0, "total", total, "currency", "USD",
                    "shipping_address_hash", shipHash, "payment_method_token", "pm_tok_hpp_abc123",
                    "captured_at", now(), "idempotency_key", "cart-001"), null);
            case 6 -> chain.append("authorization", "psp", "stripe:ch_3Abc", null, m(
                    "psp", "stripe", "charge_id", "ch_3Abc", "payment_method_token", "pm_tok_hpp_abc123",
                    "result", "approved", "amount", total, "currency", "USD", "network_transaction_id", "NTI9F3A21C07",
                    "card_brand", "visa", "card_last4", "4242", "three_ds_result", "authenticated", "three_ds_version", "2.2.0",
                    "authorized_at", now(), "idempotency_key", "pi_3Abc"), null);
            case 7 -> chain.append("fulfillment", "fulfillment_provider", "ups", null, m(
                    "carrier", "ups", "tracking_number", "1Z999AA10123456784", "status", "delivered",
                    "delivery_address_hash", shipHash, "delivery_address_match", true,
                    "delivered_at", now(), "idempotency_key", "ful-001"), null);
            default -> throw new IllegalStateException("chain is complete");
        };
    }
}

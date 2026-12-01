# Protocol adapter sketch

One adapter per protocol. `capture` normalizes raw wire evidence into a wrapper inside the delegation artifact;
`verify` re-checks it later. Adapters never sign: signatures come from the protocol's own parties, and only the
chain's server key signs artifacts. `DelegationAssembler` runs all adapters, picks the dominant protocol, and
computes the S/A/B/C/D tier from adapter roles.

    ProtocolAdapter            interface: protocol, wrapperKey, role, dominance, specDefined, capture, verify
    BaseAdapter                copies raw evidence, enforces required fields
    Adapters.{Tap,Ap2,Session,Mcp,Pap,A2a}   demo implementations (marked where real validation goes)
    DelegationAssembler        assemble(CaptureContext) -> protocol_metadata; verify(...) -> results + tier
    SimulatedParties           DEMO ONLY: fabricates raw evidence so the flow runs

| Adapter | Raw evidence to capture in production | Verify in production | In AEP v1.0.1 |
|---|---|---|---|
| TAP | HTTP Message Signature headers on the agent request | RFC 9421 components, key directory, expiry, nonce, domain binding | yes |
| AP2 | User-signed mandate(s) | Signature, mandate vs. cart (amount, items), expiry | yes |
| UCP / ACP | Checkout session id and merchant acknowledgement | Merchant signature, session state | yes |
| MCP / WebMCP | Tool call request and result | Result hash, server belongs to merchant | yes (WebMCP mapping is my inference) |
| PAP (Poppy) | Client metadata document URL, Poppy-Session header, session token | Header signature, key-bound token, scopes | no, extension |
| A2A | Task id, peer, transcript | Recompute hash from stored transcript | no, extension |

Protocol details above are my reading of public docs. Poppy is a v0.1 draft, so check each against its spec.

## Adding an adapter
1. Extend `BaseAdapter`; set `wrapperKey`, `role`, `dominance`, `specDefined`, and the required fields.
2. Implement `verify` with the protocol's real checks. Return `WrapperResult.fail(reason)`, never throw.
3. Add it to `DelegationAssembler.standard(...)` and cover it in `DelegationAssemblerTest`.
4. If it is not in the AEP spec, set `specDefined=false` so it can never be the dominant protocol, and propose it to the consortium.

## Open design questions for the team
- Capture point: edge proxy, merchant backend, or per-protocol webhook? Each protocol may arrive on a different path.
- Where raw evidence lives (object store) versus the hash and normalized wrapper in the chain.
- Failure policy: reject the checkout, or record the evidence as unverified and continue.
- Protocol versioning: wrappers should carry the version they were captured under.

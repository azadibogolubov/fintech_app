package com.example.aep.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/chains")
@Tag(name = "Chains", description = "Build and verify one agentic checkout evidence chain")
@ApiResponses({
        @ApiResponse(responseCode = "404", description = "Unknown chain id",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "409", description = "A guard rejected the operation",
                content = @Content(schema = @Schema(implementation = ApiError.class)))})
public class ChainController {
    private final ChainService service;

    public ChainController(ChainService service) { this.service = service; }

    @PostMapping
    @Operation(summary = "Start a new demo transaction", description = "Creates an empty chain with its own server signing key.")
    public ChainView create() { return service.create(); }

    @GetMapping("/{id}")
    @Operation(summary = "Get the chain and its verification report")
    public ChainView get(@PathVariable String id) { return service.get(id); }

    @PostMapping("/{id}/next")
    @Operation(summary = "Append the next artifact",
            description = "Order: discovery, referral, intent, delegation, policy, cart, authorization (seals), fulfillment.")
    public ChainView next(@PathVariable String id) { return service.next(id); }

    @PostMapping("/{id}/run-all")
    @Operation(summary = "Append every remaining artifact")
    public ChainView runAll(@PathVariable String id) { return service.runAll(id); }

    @PostMapping("/{id}/undo")
    @Operation(summary = "Restore the artifact changed by /tamper", description = "409 if nothing was tampered.")
    public ChainView undo(@PathVariable String id) { return service.undo(id); }

    @PostMapping("/{id}/tamper")
    @Operation(summary = "Simulate an attacker editing the cart total in the live chain",
            description = "Changes the in-memory chain only. The ledger copy is unaffected.")
    public ChainView tamper(@PathVariable String id,
                            @Parameter(description = "true also recomputes the artifact hash (signature is kept, so it still fails)")
                            @RequestParam(defaultValue = "false") boolean rehash) {
        return service.tamper(id, rehash);
    }

    @PostMapping("/{id}/append")
    @Operation(summary = "Attempt a write after the seal",
            description = "Always 409: rejected as sealed, or as not sealed yet. Demonstrates the seal.")
    public ChainView append(@PathVariable String id,
                            @Parameter(description = "Artifact type to attempt") @RequestParam(defaultValue = "cart") String type) {
        return service.probeAfterSeal(id, type);
    }
}

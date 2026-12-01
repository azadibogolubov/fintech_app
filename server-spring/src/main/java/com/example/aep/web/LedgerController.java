package com.example.aep.web;

import com.example.aep.store.EvidenceStore.TransactionSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/ledger")
@Tag(name = "Ledger", description = "Append-only SQLite record of every transaction")
@ApiResponses({
        @ApiResponse(responseCode = "404", description = "Unknown chain id",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "409", description = "The database rejected the operation",
                content = @Content(schema = @Schema(implementation = ApiError.class)))})
public class LedgerController {
    private final ChainService service;

    public LedgerController(ChainService service) { this.service = service; }

    @GetMapping
    @Operation(summary = "List tracked transactions", description = "Rows of the transaction_summary view, newest first.")
    public List<TransactionSummary> list() { return service.ledgerSummaries(); }

    @GetMapping("/{id}")
    @Operation(summary = "Stored rows for one chain, verified independently of the live chain")
    public LedgerView get(@PathVariable String id) { return service.ledger(id); }

    @PostMapping("/{id}/try-update")
    @Operation(summary = "Issue a raw SQL UPDATE against the ledger",
            description = "Always rejected by the database with 409. Demonstrates append-only enforcement.")
    public void tryUpdate(@PathVariable String id) { service.attemptLedgerUpdate(id); }
}

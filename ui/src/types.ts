export interface Checks { link: boolean; hash: boolean; sig: boolean }
export interface Artifact {
  seq: number; artifact_type: string; actor_type: string; actor_id: string; interaction_channel: string | null;
  payload: Record<string, unknown>; metadata: Record<string, unknown> | null;
  previous_hash: string | null; timestamp: string; current_hash: string; server_sig: string; checks: Checks;
}
export interface Verification {
  valid: boolean; hash_chain_intact: boolean; hashes_match: boolean; signatures_valid: boolean;
  chain_complete: boolean; verified: number; strength_tier: string; errors: string[];
}
export interface ChainView {
  id: string; sealed: boolean; sealed_bundle_hash: string | null; total_steps: number; next_step: string | null;
  can_tamper: boolean; can_undo: boolean; artifacts: Artifact[]; wrappers: Record<string, boolean> | null;
  verification: Verification;
}

export interface TransactionSummary {
  chain_id: string; txn_type: string; created_at: string; artifact_count: number;
  last_artifact_type: string | null; sealed_bundle_hash: string | null;
}
export interface LedgerView {
  chain_id: string; live_matches_ledger: boolean; sealed_bundle_hash: string | null;
  verification: Verification; artifacts: Artifact[];
}

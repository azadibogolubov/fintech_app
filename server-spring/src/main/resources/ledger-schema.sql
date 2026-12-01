-- Append-only evidence ledger. Statements are separated by lines containing only "-- ;;" (triggers contain semicolons).
-- Defence in depth: the Java writer enforces the same rules, but the database refuses to break them even for raw SQL.

CREATE TABLE IF NOT EXISTS chains (
  chain_id          TEXT PRIMARY KEY,
  txn_type          TEXT NOT NULL,
  server_public_key TEXT NOT NULL,
  created_at        TEXT NOT NULL
)
-- ;;
CREATE TABLE IF NOT EXISTS artifacts (
  chain_id            TEXT    NOT NULL REFERENCES chains(chain_id),
  seq                 INTEGER NOT NULL CHECK (seq >= 1),
  artifact_type       TEXT    NOT NULL,
  actor_type          TEXT    NOT NULL,
  actor_id            TEXT    NOT NULL,
  interaction_channel TEXT,
  payload_json        TEXT    NOT NULL,
  metadata_json       TEXT,
  previous_hash       TEXT,
  timestamp           TEXT    NOT NULL,
  current_hash        TEXT    NOT NULL UNIQUE,
  server_sig          TEXT    NOT NULL,
  PRIMARY KEY (chain_id, seq)
) WITHOUT ROWID
-- ;;
CREATE TABLE IF NOT EXISTS seals (
  chain_id           TEXT PRIMARY KEY REFERENCES chains(chain_id),
  sealed_bundle_hash TEXT NOT NULL,
  sealed_at          TEXT NOT NULL
)
-- ;;
CREATE TRIGGER IF NOT EXISTS chains_no_update BEFORE UPDATE ON chains
BEGIN SELECT RAISE(ABORT, 'ledger is append-only: UPDATE rejected'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS chains_no_delete BEFORE DELETE ON chains
BEGIN SELECT RAISE(ABORT, 'ledger is append-only: DELETE rejected'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS artifacts_no_update BEFORE UPDATE ON artifacts
BEGIN SELECT RAISE(ABORT, 'ledger is append-only: UPDATE rejected'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS artifacts_no_delete BEFORE DELETE ON artifacts
BEGIN SELECT RAISE(ABORT, 'ledger is append-only: DELETE rejected'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS seals_no_update BEFORE UPDATE ON seals
BEGIN SELECT RAISE(ABORT, 'ledger is append-only: UPDATE rejected'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS seals_no_delete BEFORE DELETE ON seals
BEGIN SELECT RAISE(ABORT, 'ledger is append-only: DELETE rejected'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS artifacts_chain_link BEFORE INSERT ON artifacts
WHEN (NEW.seq = 1 AND NEW.previous_hash IS NOT NULL)
  OR (NEW.seq > 1 AND (NEW.previous_hash IS NULL OR NEW.previous_hash IS NOT
        (SELECT current_hash FROM artifacts WHERE chain_id = NEW.chain_id AND seq = NEW.seq - 1)))
BEGIN SELECT RAISE(ABORT, 'previous_hash does not match the preceding artifact'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS artifacts_sealed BEFORE INSERT ON artifacts
WHEN NEW.artifact_type <> 'fulfillment' AND EXISTS (SELECT 1 FROM seals WHERE chain_id = NEW.chain_id)
BEGIN SELECT RAISE(ABORT, 'chain is sealed; only fulfillment may be appended'); END
-- ;;
CREATE TRIGGER IF NOT EXISTS seals_match_authorization BEFORE INSERT ON seals
WHEN NOT EXISTS (SELECT 1 FROM artifacts WHERE chain_id = NEW.chain_id
                   AND artifact_type = 'authorization' AND current_hash = NEW.sealed_bundle_hash)
BEGIN SELECT RAISE(ABORT, 'seal must reference the authorization artifact'); END
-- ;;
CREATE VIEW IF NOT EXISTS transaction_summary AS
SELECT c.chain_id, c.txn_type, c.created_at,
       (SELECT COUNT(*) FROM artifacts a WHERE a.chain_id = c.chain_id) AS artifact_count,
       (SELECT artifact_type FROM artifacts a WHERE a.chain_id = c.chain_id ORDER BY seq DESC LIMIT 1) AS last_artifact_type,
       s.sealed_bundle_hash
FROM chains c LEFT JOIN seals s ON s.chain_id = c.chain_id

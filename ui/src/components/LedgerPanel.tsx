import { useEffect, useState } from "react";
import { api } from "../api";
import type { LedgerView, TransactionSummary } from "../types";

interface Props { chainId: string; version: string }

/** Shows what the append-only SQLite ledger holds, independent of the live in-memory chain. */
export function LedgerPanel({ chainId, version }: Props) {
  const [ledger, setLedger] = useState<LedgerView | null>(null);
  const [list, setList] = useState<TransactionSummary[]>([]);
  const [note, setNote] = useState("");
  const [unavailable, setUnavailable] = useState(false);

  useEffect(() => {
    let live = true;
    Promise.all([api.ledger(chainId).catch(() => null), api.ledgerList().catch(() => null)]).then(([l, s]) => {
      if (!live) return;
      setUnavailable(s === null);
      setLedger(l);
      setList(s ?? []);
    });
    return () => { live = false; };
  }, [chainId, version]);

  if (unavailable) return <p className="note">The ledger needs the Spring backend (server-spring). The plain-JDK server has no database.</p>;

  const tryUpdate = async () => {
    try { await api.ledgerUpdate(chainId); setNote("Unexpected: the update was accepted."); }
    catch (e) { setNote(e instanceof Error ? e.message : String(e)); }
  };

  return (
    <>
      <div className="grp">Ledger (append-only SQLite)</div>
      {ledger ? (
        <div className="tier">
          <span className={"pill " + (ledger.verification.valid ? "ok" : "no")}>{ledger.verification.valid ? "Ledger copy valid" : "Ledger copy invalid"}</span>
          <span className="pill na">{ledger.artifacts.length} rows</span>
          <span className={"pill " + (ledger.live_matches_ledger ? "ok" : "no")}>{ledger.live_matches_ledger ? "Live chain matches ledger" : "Live chain differs from ledger"}</span>
        </div>
      ) : <p className="note">No rows yet for this chain.</p>}
      <div className="bar"><button onClick={tryUpdate}>Try SQL UPDATE on the ledger</button></div>
      {note && <p className="msg bad">{note}</p>}
      {list.length > 0 && (
        <table className="tx">
          <thead><tr><th>Transaction</th><th>Artifacts</th><th>Last</th><th>Sealed</th></tr></thead>
          <tbody>{list.map(t => (
            <tr key={t.chain_id}><td>{t.chain_id}{t.chain_id === chainId ? " (this)" : ""}</td><td>{t.artifact_count}</td>
              <td>{t.last_artifact_type ?? "none"}</td><td>{t.sealed_bundle_hash ? "yes" : "no"}</td></tr>
          ))}</tbody>
        </table>
      )}
    </>
  );
}

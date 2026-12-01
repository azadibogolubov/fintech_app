import type { Artifact } from "../types";

const short = (h: string | null) => (h ? h.slice(7, 19) + "…" : "none");

export function ChainList({ items, selected, onSelect }: { items: Artifact[]; selected: number; onSelect: (i: number) => void }) {
  if (!items.length) return <p className="empty">No artifacts yet.</p>;
  return (
    <ol className="chain">
      {items.map((a, i) => {
        const bad = !(a.checks.link && a.checks.hash && a.checks.sig);
        const parts = [!a.checks.hash && "hash", !a.checks.sig && "signature", !a.checks.link && "link"].filter(Boolean);
        return (
          <li key={a.seq}>
            {i > 0 && (
              <div className={"link" + (a.checks.link ? "" : " cut")}>{a.checks.link ? "previous_hash matches" : "link broken"}</div>
            )}
            <button
              className={"item" + (bad ? " broken" : "") + (a.artifact_type === "authorization" ? " seal" : "")}
              aria-current={i === selected}
              onClick={() => onSelect(i)}
            >
              <div className="row">
                <span className="t">{a.seq}. {a.artifact_type}</span>
                <span className={"st " + (bad ? "no" : "ok")}>{bad ? "Broken: " + parts.join(", ") : "Verified"}</span>
              </div>
              <div className="who">{a.actor_type}{a.artifact_type === "authorization" ? " · seals the chain" : ""}</div>
              <div className="h">{short(a.current_hash)}</div>
            </button>
          </li>
        );
      })}
    </ol>
  );
}

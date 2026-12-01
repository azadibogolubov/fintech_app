import { useCallback, useEffect, useState } from "react";
import { api } from "./api";
import type { ChainView } from "./types";
import { ChainList } from "./components/ChainList";
import { ArtifactDetail } from "./components/ArtifactDetail";
import { ProtocolChips } from "./components/ProtocolChips";
import { TamperPanel } from "./components/TamperPanel";
import { LedgerPanel } from "./components/LedgerPanel";

export default function App() {
  const [view, setView] = useState<ChainView | null>(null);
  const [sel, setSel] = useState(-1);
  const [msg, setMsg] = useState<{ text: string; bad?: boolean }>({ text: "" });
  const [busy, setBusy] = useState(false);

  // Runs a server call, shows the new chain state, and surfaces guard rejections as messages.
  const act = useCallback(async (fn: () => Promise<ChainView>, ok = "", focusLast = true) => {
    setBusy(true);
    try {
      const v = await fn();
      setView(v);
      if (focusLast) setSel(v.artifacts.length - 1);
      setMsg({ text: ok });
    } catch (e) {
      setMsg({ text: e instanceof Error ? e.message : String(e), bad: true });
    } finally {
      setBusy(false);
    }
  }, []);

  const reset = useCallback(() => act(api.create, "", true).then(() => setSel(-1)), [act]);
  useEffect(() => { void reset(); }, [reset]);

  if (!view) {
    return <div className="wrap"><p className="sub">{msg.bad ? `Cannot reach the Java service: ${msg.text}. Start it with “java AepServer.java”.` : "Connecting…"}</p></div>;
  }
  const v = view.verification;
  const cartIdx = view.artifacts.findIndex(a => a.artifact_type === "cart");

  return (
    <div className="wrap">
      <h1>Agentic checkout evidence chain</h1>
      <p className="sub">The Java service hashes, signs and verifies every record. This page only calls its API. Step through a purchase, then try to tamper with it.</p>
      <div className="grid">
        <section className="panel">
          <div className="bar">
            <button className="primary" disabled={busy || !view.next_step} onClick={() => act(() => api.next(view.id))}>
              {view.next_step ? `Add next step: ${view.next_step}` : "Chain complete"}
            </button>
            <button disabled={busy || !view.next_step} onClick={() => act(() => api.runAll(view.id), "All eight artifacts added.")}>Run all</button>
            <button disabled={busy} onClick={() => void reset()}>Reset</button>
          </div>
          <TamperPanel
            view={view} busy={busy}
            onTamper={rehash => act(() => api.tamper(view.id, rehash),
              rehash ? "Hash recomputed, but without the server key the signature fails and the next record’s link breaks."
                     : "Cart total changed to 1 without touching the hash. The stored hash no longer matches.", false).then(() => setSel(cartIdx))}
            onUndo={() => act(() => api.undo(view.id), "Edit undone.", false)}
            onProbe={() => act(() => api.writeAfterSeal(view.id), "", false)}
          />
          <div className={"msg" + (msg.bad ? " bad" : "")} role="status" aria-live="polite">{msg.text}</div>
          <ChainList items={view.artifacts} selected={sel} onSelect={setSel} />
        </section>
        <section className="panel">
          {view.artifacts.length > 0 && (
            <div className="tier">
              <span className={"pill " + (v.valid ? "ok" : "no")}>{v.valid ? "Chain valid" : "Chain invalid"}</span>
              <span className="pill na">{view.artifacts.length} of {view.total_steps} artifacts</span>
              <span className={"pill " + (view.sealed ? "ok" : "na")}>{view.sealed ? "Sealed" : "Not sealed"}</span>
              <span className="pill na">Evidence strength: {view.wrappers ? v.strength_tier : "n/a"}</span>
            </div>
          )}
          <ProtocolChips wrappers={view.wrappers} />
          <ul className="errs">{v.errors.map(e => <li key={e}>{e}</li>)}</ul>
          <ArtifactDetail artifact={view.artifacts[sel]} />
          <LedgerPanel chainId={view.id} version={view.artifacts.map(a => a.current_hash).join()} />
          <p className="note">Purple dashed chips are extensions added for this demo: PAP (Poppy) and A2A are not in AEP v1.0.1.</p>
        </section>
      </div>
    </div>
  );
}

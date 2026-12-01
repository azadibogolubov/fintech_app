import type { ChainView } from "../types";

interface Props { view: ChainView; busy: boolean; onTamper: (rehash: boolean) => void; onUndo: () => void; onProbe: () => void }

export function TamperPanel({ view, busy, onTamper, onUndo, onProbe }: Props) {
  const off = busy || !view.can_tamper;
  return (
    <>
      <div className="grp">Try to break it (runs on the server)</div>
      <div className="bar">
        <button disabled={off} onClick={() => onTamper(false)}>Edit cart total</button>
        <button disabled={off} onClick={() => onTamper(true)}>Edit and re-hash</button>
        <button disabled={busy || !view.can_undo} onClick={onUndo}>Undo edit</button>
        <button disabled={busy || !view.sealed} onClick={onProbe}>Write after seal</button>
      </div>
    </>
  );
}

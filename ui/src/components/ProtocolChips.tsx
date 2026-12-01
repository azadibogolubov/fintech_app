const EXTENSIONS = new Set(["PAP", "A2A"]);   // not in AEP v1.0.1

export function ProtocolChips({ wrappers }: { wrappers: Record<string, boolean> | null }) {
  if (!wrappers) return null;
  return (
    <div className="bar">
      {Object.entries(wrappers).map(([name, ok]) => (
        <span key={name} className={`pill ${ok ? "ok" : "no"}${EXTENSIONS.has(name) ? " ext" : ""}`}>
          {name}: {ok ? "verified" : "failed"}
        </span>
      ))}
    </div>
  );
}

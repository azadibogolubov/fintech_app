import type { Artifact } from "../types";

export function ArtifactDetail({ artifact }: { artifact?: Artifact }) {
  if (!artifact) return <pre tabIndex={0}>Nothing yet. Choose “Add next step”.</pre>;
  const view = {
    current_hash: artifact.current_hash,
    previous_hash: artifact.previous_hash,
    server_sig: artifact.server_sig.slice(0, 24) + "…",
    actor: `${artifact.actor_type} / ${artifact.actor_id}`,
    payload: artifact.payload,
  };
  return (
    <>
      <div className="grp">{artifact.artifact_type}: payload and hashes</div>
      <pre tabIndex={0}>{JSON.stringify(view, null, 2)}</pre>
    </>
  );
}

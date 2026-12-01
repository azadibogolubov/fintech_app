import type { ChainView, LedgerView, TransactionSummary } from "./types";

// Thin client over the Java evidence service. Guard rejections arrive as 409 { error }.
async function call<T = ChainView>(path: string, method = "GET"): Promise<T> {
  const res = await fetch("/api" + path, { method });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(body.error ?? res.statusText);
  return body as T;
}

export const api = {
  create: () => call("/chains", "POST"),
  next: (id: string) => call(`/chains/${id}/next`, "POST"),
  runAll: (id: string) => call(`/chains/${id}/run-all`, "POST"),
  tamper: (id: string, rehash: boolean) => call(`/chains/${id}/tamper?rehash=${rehash}`, "POST"),
  undo: (id: string) => call(`/chains/${id}/undo`, "POST"),
  writeAfterSeal: (id: string) => call(`/chains/${id}/append?type=cart`, "POST"),

  // ledger endpoints exist on the Spring backend only
  ledgerList: () => call<TransactionSummary[]>("/ledger"),
  ledger: (id: string) => call<LedgerView>(`/ledger/${id}`),
  ledgerUpdate: (id: string) => call<unknown>(`/ledger/${id}/try-update`, "POST"),
};

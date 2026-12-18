import type { StatsFilter, TradeFilter } from "../api/types";

/** Query keys in one place so mutations can invalidate exactly what they change. */
export const queryKeys = {
  brokers: ["brokers"] as const,
  accounts: ["accounts"] as const,
  account: (id: string) => ["accounts", id] as const,
  credentials: (accountId: string) => ["accounts", accountId, "credentials"] as const,
  syncRuns: (accountId: string) => ["accounts", accountId, "sync-runs"] as const,
  /** Everything derived from synced data; invalidated after every sync. */
  stats: ["stats"] as const,
  trades: (f: TradeFilter) => ["stats", "trades", f] as const,
  positions: (accountIds?: string[]) => ["stats", "positions", accountIds ?? []] as const,
  dashboard: (f: StatsFilter & { zone?: string }) => ["stats", "dashboard", f] as const,
};

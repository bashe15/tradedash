import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, unwrap } from "../api/client";
import type { SyncRequest } from "../api/types";
import { queryKeys } from "./keys";

/** A sync waits for the broker (IBKR: 10-60 s), so callers should show progress while pending. */
export function useSyncAll() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (range?: SyncRequest) => unwrap(api().POST("/api/sync", { body: range })),
    onSettled: () => {
      qc.invalidateQueries({ queryKey: queryKeys.stats });
      qc.invalidateQueries({ queryKey: queryKeys.accounts });
    },
  });
}

export function useSyncAccount(accountId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (range?: SyncRequest) =>
      unwrap(api().POST("/api/accounts/{accountId}/sync", { params: { path: { accountId } }, body: range })),
    onSettled: () => {
      qc.invalidateQueries({ queryKey: queryKeys.stats });
      qc.invalidateQueries({ queryKey: queryKeys.syncRuns(accountId) });
    },
  });
}

export function useSyncRuns(accountId: string, limit = 20) {
  return useQuery({
    queryKey: queryKeys.syncRuns(accountId),
    queryFn: () =>
      unwrap(
        api().GET("/api/accounts/{accountId}/sync-runs", {
          params: { path: { accountId }, query: { limit } },
        }),
      ),
  });
}

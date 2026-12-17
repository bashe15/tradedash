import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, ApiError, unwrap } from "../api/client";
import type { RegisterBrokerAccountRequest, SaveCredentialsRequest } from "../api/types";
import { queryKeys } from "./keys";

export function useAccounts() {
  return useQuery({
    queryKey: queryKeys.accounts,
    queryFn: () => unwrap(api().GET("/api/accounts")),
  });
}

export function useRegisterAccount() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: RegisterBrokerAccountRequest) => unwrap(api().POST("/api/accounts", { body })),
    onSuccess: () => qc.invalidateQueries({ queryKey: queryKeys.accounts }),
  });
}

/** Stored credentials (token masked), or null when none are saved yet. */
export function useCredentials(accountId: string) {
  return useQuery({
    queryKey: queryKeys.credentials(accountId),
    queryFn: async () => {
      try {
        return await unwrap(
          api().GET("/api/accounts/{accountId}/credentials", { params: { path: { accountId } } }),
        );
      } catch (e) {
        if (e instanceof ApiError && e.status === 404) return null;
        throw e;
      }
    },
  });
}

export function useSaveCredentials(accountId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: SaveCredentialsRequest) =>
      unwrap(api().PUT("/api/accounts/{accountId}/credentials", { params: { path: { accountId } }, body })),
    onSuccess: (data) => qc.setQueryData(queryKeys.credentials(accountId), data),
  });
}

export function useDeleteCredentials(accountId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () =>
      unwrap(api().DELETE("/api/accounts/{accountId}/credentials", { params: { path: { accountId } } })),
    onSuccess: () => qc.setQueryData(queryKeys.credentials(accountId), null),
  });
}

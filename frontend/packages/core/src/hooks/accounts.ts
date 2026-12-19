import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, ApiError, unwrap } from "../api/client";
import type { BrokerType, RegisterBrokerAccountRequest, SaveCredentialsRequest } from "../api/types";
import { queryKeys } from "./keys";

/** Supported brokers and their credential fields. Fixed per backend version, so it is fetched once. */
export function useBrokers() {
  return useQuery({
    queryKey: queryKeys.brokers,
    queryFn: () => unwrap(api().GET("/api/brokers")),
    staleTime: Infinity,
  });
}

/** One broker's description from [useBrokers], or undefined while loading. */
export function useBroker(type: BrokerType) {
  return useBrokers().data?.find((b) => b.type === type);
}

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

/** Stored credentials (secrets masked), or null when none are saved yet. */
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
    // The request body holds plaintext secrets; drop the mutation (and its variables) as soon as no component uses it.
    gcTime: 0,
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

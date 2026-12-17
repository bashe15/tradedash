import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { api, unwrap } from "../api/client";
import type { StatsFilter, TradeFilter } from "../api/types";
import { queryKeys } from "./keys";

function accountParam(ids?: string[]) {
  return ids && ids.length > 0 ? ids : undefined;
}

export function useTrades(filter: TradeFilter = {}) {
  return useQuery({
    queryKey: queryKeys.trades(filter),
    queryFn: () =>
      unwrap(
        api().GET("/api/trades", {
          params: {
            query: {
              accountId: accountParam(filter.accountIds),
              ticker: filter.ticker || undefined,
              from: filter.from || undefined,
              to: filter.to || undefined,
              limit: filter.limit,
              offset: filter.offset,
            },
          },
        }),
      ),
    placeholderData: keepPreviousData,
  });
}

export function usePositions(accountIds?: string[]) {
  return useQuery({
    queryKey: queryKeys.positions(accountIds),
    queryFn: () =>
      unwrap(api().GET("/api/positions", { params: { query: { accountId: accountParam(accountIds) } } })),
  });
}

/** [zone] is an IANA zone for daily/monthly buckets; pass the user's zone. */
export function useDashboard(filter: StatsFilter & { zone?: string } = {}) {
  return useQuery({
    queryKey: queryKeys.dashboard(filter),
    queryFn: () =>
      unwrap(
        api().GET("/api/dashboard", {
          params: {
            query: {
              accountId: accountParam(filter.accountIds),
              from: filter.from || undefined,
              to: filter.to || undefined,
              zone: filter.zone,
            },
          },
        }),
      ),
    placeholderData: keepPreviousData,
  });
}

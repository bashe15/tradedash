import type { StatsFilter } from "@tradedash/core";
import { useCallback, useMemo } from "react";
import { useSearchParams } from "react-router";

/** Account and date range live in the URL so views can be bookmarked and shared between pages. */
export function useStatsFilter() {
  const [params, setParams] = useSearchParams();

  const filter = useMemo<StatsFilter>(() => {
    const account = params.get("account");
    return {
      accountIds: account ? [account] : undefined,
      from: params.get("from") ?? undefined,
      to: params.get("to") ?? undefined,
    };
  }, [params]);

  const update = useCallback(
    (patch: { account?: string | null; from?: string | null; to?: string | null }) => {
      setParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          for (const [k, v] of Object.entries(patch)) {
            if (v === undefined) continue;
            if (v === null || v === "") next.delete(k);
            else next.set(k, v);
          }
          return next;
        },
        { replace: true },
      );
    },
    [setParams],
  );

  return { filter, account: params.get("account") ?? "", update };
}

import { useAccounts, useTrades } from "@tradedash/core";
import { useEffect, useState } from "react";
import { useStatsFilter } from "../../../shared/hooks/useStatsFilter";
import { Button } from "../../../shared/ui/button";
import { Card, CardContent } from "../../../shared/ui/card";
import { FilterBar } from "../../../shared/ui/FilterBar";
import { Input, Label } from "../../../shared/ui/form";
import { EmptyState, ErrorBox, Spinner } from "../../../shared/ui/states";
import { TradesTable } from "../components/TradesTable";

const PAGE_SIZE = 100;

export function TradesPage() {
  const { filter } = useStatsFilter();
  const [ticker, setTicker] = useState("");
  const [debouncedTicker, setDebouncedTicker] = useState("");
  const [page, setPage] = useState(0);

  useEffect(() => {
    const t = setTimeout(() => setDebouncedTicker(ticker.trim().toUpperCase()), 300);
    return () => clearTimeout(t);
  }, [ticker]);

  // Back to the first page whenever the filters change.
  useEffect(() => setPage(0), [filter, debouncedTicker]);

  const accounts = useAccounts();
  const trades = useTrades({ ...filter, ticker: debouncedTicker || undefined, limit: PAGE_SIZE, offset: page * PAGE_SIZE });
  const rows = trades.data ?? [];

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <h1 className="text-xl font-semibold">Trades</h1>
        <div className="flex flex-wrap items-end gap-3">
          <div className="w-32">
            <Label htmlFor="f-ticker">Ticker</Label>
            <Input id="f-ticker" placeholder="AAPL" value={ticker} onChange={(e) => setTicker(e.target.value)} />
          </div>
          <FilterBar />
        </div>
      </div>

      {trades.isPending && <Spinner />}
      {trades.isError && <ErrorBox error={trades.error} />}
      {trades.isSuccess && rows.length === 0 && page === 0 && (
        <EmptyState title="No closed trades">Sync an account, or change the filters.</EmptyState>
      )}
      {rows.length > 0 && (
        <Card>
          <CardContent className="p-0">
            <TradesTable trades={rows} accounts={accounts.data ?? []} />
          </CardContent>
        </Card>
      )}
      {(page > 0 || rows.length === PAGE_SIZE) && (
        <div className="flex items-center justify-end gap-2 text-sm">
          <span className="text-slate-500">Page {page + 1}</span>
          <Button variant="outline" size="sm" disabled={page === 0 || trades.isFetching} onClick={() => setPage((p) => p - 1)}>
            Previous
          </Button>
          <Button variant="outline" size="sm" disabled={rows.length < PAGE_SIZE || trades.isFetching} onClick={() => setPage((p) => p + 1)}>
            Next
          </Button>
        </div>
      )}
    </div>
  );
}

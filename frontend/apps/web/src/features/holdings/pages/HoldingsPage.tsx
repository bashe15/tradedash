import { formatDate, formatMoney, holdingsSummary, useAccounts, useBrokers, usePositions } from "@tradedash/core";
import { useMemo } from "react";
import { useStatsFilter } from "../../../shared/hooks/useStatsFilter";
import { Card, CardContent, CardHeader, CardTitle } from "../../../shared/ui/card";
import { Label, Select } from "../../../shared/ui/form";
import { EmptyState, ErrorBox, Spinner } from "../../../shared/ui/states";
import { HoldingsChart } from "../components/HoldingsChart";
import { HoldingsTable } from "../components/HoldingsTable";
import { formatPnl, pnlTone } from "../components/format";

const toneText = { good: "text-emerald-700", bad: "text-rose-700", neutral: "text-slate-900" } as const;

/** What you hold now (stocks and options), valued at the broker's mark price from the last sync. */
export function HoldingsPage() {
  const { filter, account, update } = useStatsFilter();
  const accounts = useAccounts();
  const brokers = useBrokers();
  const positions = usePositions(filter.accountIds);
  const summary = useMemo(() => holdingsSummary(positions.data ?? []), [positions.data]);
  const totals = summary.totals;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold">Holdings</h1>
          <p className="text-sm text-slate-500">
            {summary.pricedAt ? `Broker prices as of ${formatDate(summary.pricedAt.slice(0, 10))}` : "Prices come from the broker on each sync."}
          </p>
        </div>
        <div className="w-56">
          <Label htmlFor="h-account">Account</Label>
          <Select id="h-account" value={account} onChange={(e) => update({ account: e.target.value })}>
            <option value="">All accounts</option>
            {accounts.data?.map((a) => (
              <option key={a.id} value={a.id}>
                {a.alias} ({brokers.data?.find((b) => b.type === a.brokerType)?.displayName ?? a.brokerType})
              </option>
            ))}
          </Select>
        </div>
      </div>

      {positions.isPending ? (
        <Spinner />
      ) : positions.isError ? (
        <ErrorBox error={positions.error} />
      ) : positions.data.length === 0 ? (
        <EmptyState title="No open positions">Sync an account to see what you hold.</EmptyState>
      ) : (
        <>
          {totals && summary.currency && (
            <div className="grid gap-4 sm:grid-cols-3">
              <Card>
                <CardContent>
                  <p className="text-xs text-slate-500">Market value</p>
                  <p className="text-lg font-semibold tabular-nums">{formatMoney(totals.marketValue, summary.currency)}</p>
                </CardContent>
              </Card>
              <Card>
                <CardContent>
                  <p className="text-xs text-slate-500">Unrealized P/L</p>
                  <p className={`text-lg font-semibold tabular-nums ${toneText[pnlTone(totals.pnl)]}`}>
                    {formatPnl(totals.pnl, totals.pnlPercent, summary.currency)}
                  </p>
                </CardContent>
              </Card>
              <Card>
                <CardContent>
                  <p className="text-xs text-slate-500">Positions</p>
                  <p className="text-lg font-semibold tabular-nums">
                    {summary.groups.map((g) => `${g.holdings.length} ${g.key === "OPTIONS" ? "options" : "stocks & ETFs"}`).join(" · ")}
                  </p>
                </CardContent>
              </Card>
            </div>
          )}
          <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(340px,0.6fr)]">
            <Card>
              <CardHeader>
                <CardTitle>Positions</CardTitle>
              </CardHeader>
              <CardContent className="pt-2">
                <HoldingsTable summary={summary} />
              </CardContent>
            </Card>
            <Card>
              <CardHeader>
                <CardTitle>Market value by holding</CardTitle>
              </CardHeader>
              <CardContent className="pt-2">
                <HoldingsChart summary={summary} />
              </CardContent>
            </Card>
          </div>
        </>
      )}
    </div>
  );
}

import {
  ApiError,
  cumulativePnlSeries,
  drawdownSeries,
  formatMoney,
  periodBars,
  useDashboard,
} from "@tradedash/core";
import { useMemo } from "react";
import { Link } from "react-router";
import { PnlBarChart } from "../../../shared/charts/PnlBarChart";
import { TimeSeriesChart } from "../../../shared/charts/TimeSeriesChart";
import { useStatsFilter } from "../../../shared/hooks/useStatsFilter";
import { Card, CardContent, CardHeader, CardTitle } from "../../../shared/ui/card";
import { FilterBar } from "../../../shared/ui/FilterBar";
import { EmptyState, ErrorBox, Spinner } from "../../../shared/ui/states";
import { KpiGrid } from "../components/KpiGrid";
import { OpenPositionsTable } from "../components/OpenPositionsTable";

const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
const EQUITY = "#257de0";
const DRAWDOWN = "#e11d48";

function monthLabel(ym: string) {
  const [y, m] = ym.split("-").map(Number);
  return new Intl.DateTimeFormat(undefined, { month: "short", year: "2-digit", timeZone: "UTC" }).format(
    new Date(Date.UTC(y ?? 1970, (m ?? 1) - 1, 1)),
  );
}

function dayLabel(d: string) {
  return new Intl.DateTimeFormat(undefined, { month: "short", day: "numeric", timeZone: "UTC" }).format(new Date(d));
}

export function DashboardPage() {
  const { filter } = useStatsFilter();
  const dashboard = useDashboard({ ...filter, zone });
  const d = dashboard.data;

  const series = useMemo(
    () =>
      d && {
        cumulative: cumulativePnlSeries(d),
        drawdown: drawdownSeries(d),
        monthly: periodBars(d.monthlyPnl),
        daily: periodBars(d.dailyPnl).slice(-90),
      },
    [d],
  );
  const money = useMemo(() => (d ? (v: number) => formatMoney(v, d.currency) : (v: number) => String(v)), [d]);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <h1 className="text-xl font-semibold">Dashboard</h1>
        <FilterBar />
      </div>

      {dashboard.isPending && <Spinner />}
      {dashboard.isError &&
        (dashboard.error instanceof ApiError && dashboard.error.status === 422 ? (
          <EmptyState title="Nothing to show yet">
            {dashboard.error.message}. <Link className="underline" to="/accounts">Set up an account</Link>, then sync it.
          </EmptyState>
        ) : (
          <ErrorBox error={dashboard.error} />
        ))}

      {d && series && (
        <>
          <KpiGrid d={d} />

          {d.trades.totalTrades === 0 && d.equityCurve.length === 0 ? (
            <EmptyState title="No trades in this period">Run a sync, or widen the date range.</EmptyState>
          ) : (
            <div className="grid gap-6 xl:grid-cols-2">
              <Card>
                <CardHeader>
                  <CardTitle>Cumulative P&L</CardTitle>
                </CardHeader>
                <CardContent>
                  <TimeSeriesChart data={series.cumulative} color={EQUITY} formatValue={money} ariaLabel="Cumulative profit and loss over time" />
                </CardContent>
              </Card>
              <Card>
                <CardHeader>
                  <CardTitle>Drawdown</CardTitle>
                </CardHeader>
                <CardContent>
                  <TimeSeriesChart data={series.drawdown} color={DRAWDOWN} formatValue={money} ariaLabel="Drawdown from the running peak over time" />
                </CardContent>
              </Card>
              <Card>
                <CardHeader>
                  <CardTitle>Monthly P&L</CardTitle>
                </CardHeader>
                <CardContent>
                  <PnlBarChart data={series.monthly} formatValue={money} formatLabel={monthLabel} />
                </CardContent>
              </Card>
              <Card>
                <CardHeader>
                  <CardTitle>Daily P&L</CardTitle>
                  <span className="text-xs text-slate-500">Last 90 trading days in range</span>
                </CardHeader>
                <CardContent>
                  <PnlBarChart data={series.daily} formatValue={money} formatLabel={dayLabel} />
                </CardContent>
              </Card>
            </div>
          )}

          <Card>
            <CardHeader>
              <CardTitle>Open positions</CardTitle>
            </CardHeader>
            <CardContent>
              <OpenPositionsTable accountIds={filter.accountIds} />
            </CardContent>
          </Card>
        </>
      )}
    </div>
  );
}

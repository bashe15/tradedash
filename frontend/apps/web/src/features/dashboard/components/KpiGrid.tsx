import { formatDate, formatDuration, formatMoney, formatNumber, formatPercent, type Dashboard } from "@tradedash/core";
import { Pnl } from "../../../shared/ui/Pnl";
import { KpiCard } from "./KpiCard";

export function KpiGrid({ d }: { d: Dashboard }) {
  const t = d.trades;
  const ccy = d.currency;
  return (
    <div className="grid grid-cols-2 gap-3 md:grid-cols-4 xl:grid-cols-6">
      <KpiCard label="Total P&L" value={<Pnl value={d.totalPnl} currency={ccy} />} hint="Trades + dividends, interest, fees" />
      <KpiCard label="Realized trade P&L" value={<Pnl value={t.netRealizedPnl} currency={ccy} />} hint={`${t.totalTrades} closed trades`} />
      <KpiCard
        label="Win rate"
        value={formatPercent(t.winRate)}
        hint={`${t.winningTrades} wins · ${t.losingTrades} losses`}
      />
      <KpiCard label="Profit factor" value={t.profitFactor ? formatNumber(t.profitFactor, 2) : "–"} hint="Gross profit / gross loss" />
      <KpiCard label="Expectancy" value={<Pnl value={t.expectancy} currency={ccy} />} hint="Average P&L per trade" />
      <KpiCard
        label="Max drawdown"
        value={<span className="text-rose-600">{formatMoney(d.drawdown.maxDrawdown, ccy)}</span>}
        hint={
          d.drawdown.peakDate
            ? `${formatPercent(d.drawdown.maxDrawdownPct)} · ${formatDate(d.drawdown.peakDate)} → ${formatDate(d.drawdown.troughDate)}`
            : undefined
        }
      />
      <KpiCard label="Average win" value={<Pnl value={t.averageWin} currency={ccy} />} hint={`Largest ${formatMoney(t.largestWin, ccy)}`} />
      <KpiCard label="Average loss" value={<Pnl value={t.averageLoss} currency={ccy} />} hint={`Largest ${formatMoney(t.largestLoss, ccy)}`} />
      <KpiCard label="Avg holding time" value={formatDuration(t.averageHoldingSeconds)} />
      <KpiCard label="Fees paid" value={formatMoney(t.totalFees, ccy)} />
      <KpiCard label="Dividends" value={<Pnl value={d.cashFlows.dividends} currency={ccy} />} hint={`Tax ${formatMoney(d.cashFlows.withholdingTax, ccy)}`} />
      <KpiCard label="Net deposits" value={formatMoney(d.cashFlows.netContributions, ccy)} />
    </div>
  );
}

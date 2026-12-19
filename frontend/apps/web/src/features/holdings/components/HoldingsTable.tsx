import { displayTicker, formatMoney, formatNumber, type Holding, type HoldingsSummary, type HoldingTotals } from "@tradedash/core";
import { Fragment } from "react";
import { cn } from "../../../shared/lib/cn";
import { formatPnl, pnlTone } from "./format";

const toneCell = {
  good: "bg-emerald-50 text-emerald-700",
  bad: "bg-rose-50 text-rose-700",
  neutral: "text-slate-500",
} as const;

function PnlCell({ pnl, percent, currency, strong }: { pnl: number | null; percent: number | null; currency: string | null; strong?: boolean }) {
  return (
    <td className={cn("whitespace-nowrap px-2 py-1.5 text-right tabular-nums", toneCell[pnlTone(pnl)], strong && "font-semibold")}>
      {formatPnl(pnl, percent, currency)}
    </td>
  );
}

function TotalsRow({ label, totals, currency, strong }: { label: string; totals: HoldingTotals; currency: string | null; strong?: boolean }) {
  return (
    <tr className={cn("bg-slate-50", strong ? "font-semibold" : "font-medium")}>
      <PnlCell pnl={totals.pnl} percent={totals.pnlPercent} currency={currency} strong={strong} />
      <td className="px-2 py-1.5" colSpan={4}>
        {label}
        {totals.unpriced > 0 && <span className="ml-2 text-xs font-normal text-slate-500">({totals.unpriced} without price)</span>}
      </td>
      <td className="px-2 py-1.5 text-right tabular-nums">{currency ? formatMoney(totals.marketValue, currency) : "–"}</td>
    </tr>
  );
}

function HoldingRow({ h }: { h: Holding }) {
  const p = h.position;
  const currency = p.currency;
  return (
    <tr className="hover:bg-slate-50">
      <PnlCell pnl={h.pnl} percent={h.pnlPercent} currency={currency} />
      <td className="whitespace-nowrap px-2 py-1.5 font-medium" title={p.ticker}>
        {displayTicker(p.ticker)}
      </td>
      <td className="px-2 py-1.5 text-right tabular-nums">{formatNumber(h.quantity)}</td>
      <td className="px-2 py-1.5 text-right tabular-nums">{formatMoney(h.avgPrice, currency)}</td>
      <td className="px-2 py-1.5 text-right tabular-nums" title={p.markPriceLocal && p.markCurrency ? `${formatMoney(p.markPriceLocal, p.markCurrency)} in ${p.markCurrency}` : undefined}>
        {h.currentPrice === null ? "–" : formatMoney(h.currentPrice, currency)}
      </td>
      <td className="px-2 py-1.5 text-right tabular-nums">{h.marketValue === null ? "–" : formatMoney(h.marketValue, currency)}</td>
    </tr>
  );
}

/** Broker-style portfolio grid: P/L first (colored), then position, prices and value, with group and grand totals. */
export function HoldingsTable({ summary }: { summary: HoldingsSummary }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead className="text-left text-xs text-slate-500">
          <tr className="border-b border-slate-200">
            <th className="px-2 py-1.5 text-right font-medium">Unrealized P/L</th>
            <th className="px-2 py-1.5 font-medium">Ticker</th>
            <th className="px-2 py-1.5 text-right font-medium">Quantity</th>
            <th className="px-2 py-1.5 text-right font-medium">Avg price</th>
            <th className="px-2 py-1.5 text-right font-medium">Current price</th>
            <th className="px-2 py-1.5 text-right font-medium">Market value</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {summary.totals && <TotalsRow label="Total" totals={summary.totals} currency={summary.currency} strong />}
          {summary.groups.map((g) => (
            <Fragment key={g.key}>
              <TotalsRow label={g.label} totals={g.totals} currency={summary.currency ?? g.holdings[0]?.position.currency ?? null} />
              {g.holdings.map((h) => (
                <HoldingRow key={h.key} h={h} />
              ))}
            </Fragment>
          ))}
        </tbody>
      </table>
    </div>
  );
}

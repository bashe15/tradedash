import { displayTicker, formatMoney, type HoldingsSummary } from "@tradedash/core";
import { Bar, BarChart, Cell, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { formatSignedPercent } from "./format";

const PROFIT = "#059669"; // emerald-600
const LOSS = "#e11d48"; // rose-600
const FLAT = "#94a3b8"; // slate-400
const MAX_BARS = 20;

interface Row {
  ticker: string;
  value: number;
  weight: number;
  pnlPercent: number | null;
  group: string;
}

/** Market value per holding (largest first), colored by unrealized P/L. Options and shares share one scale. */
export function HoldingsChart({ summary }: { summary: HoldingsSummary }) {
  const currency = summary.currency;
  const rows: Row[] = summary.groups
    .flatMap((g) =>
      g.holdings
        .filter((h) => h.marketValue !== null)
        .map((h) => ({
          ticker: displayTicker(h.position.ticker),
          value: Math.abs(h.marketValue ?? 0),
          weight: h.weight ?? 0,
          pnlPercent: h.pnlPercent,
          group: g.label,
        })),
    )
    .sort((a, b) => b.value - a.value)
    .slice(0, MAX_BARS);

  if (rows.length === 0) {
    return <p className="text-sm text-slate-500">No prices yet. Sync an account whose report includes open positions.</p>;
  }

  const money = (v: number) => (currency ? formatMoney(v, currency) : v.toLocaleString());
  const compact = (v: number) => new Intl.NumberFormat(undefined, { notation: "compact", maximumFractionDigits: 1 }).format(v);
  return (
    <ResponsiveContainer width="100%" height={Math.max(160, rows.length * 28 + 24)}>
      <BarChart data={rows} layout="vertical" margin={{ top: 0, right: 16, bottom: 0, left: 8 }} barCategoryGap={4}>
        <XAxis type="number" tickFormatter={compact} tick={{ fontSize: 11, fill: "#64748b" }} tickLine={false} axisLine={false} />
        <YAxis type="category" dataKey="ticker" width={128} tick={{ fontSize: 11, fill: "#334155" }} tickLine={false} axisLine={false} />
        <Tooltip
          cursor={{ fill: "#f1f5f9" }}
          contentStyle={{ fontSize: 12, borderRadius: 6, borderColor: "#e2e8f0" }}
          formatter={(v, _name, item) => {
            const row = item.payload as Row;
            return [`${money(Number(v))} · ${(row.weight * 100).toFixed(1)}% of portfolio · P/L ${formatSignedPercent(row.pnlPercent)}`, row.group];
          }}
        />
        <Bar dataKey="value" radius={2} maxBarSize={20}>
          {rows.map((r) => (
            <Cell key={r.ticker} fill={r.pnlPercent === null || r.pnlPercent === 0 ? FLAT : r.pnlPercent > 0 ? PROFIT : LOSS} />
          ))}
        </Bar>
      </BarChart>
    </ResponsiveContainer>
  );
}

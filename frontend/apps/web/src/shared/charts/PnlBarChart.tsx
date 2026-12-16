import type { BarPoint } from "@tradedash/core";
import { Bar, BarChart, Cell, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";

const PROFIT = "#059669"; // emerald-600
const LOSS = "#e11d48"; // rose-600

interface Props {
  data: BarPoint[];
  formatValue: (v: number) => string;
  formatLabel?: (label: string) => string;
  height?: number;
}

/** P&L per period. Bars above zero are profit, below are loss; the tooltip prints the signed amount. */
export function PnlBarChart({ data, formatValue, formatLabel = (l) => l, height = 260 }: Props) {
  return (
    <ResponsiveContainer width="100%" height={height}>
      <BarChart data={data} margin={{ top: 8, right: 8, bottom: 0, left: 8 }} barCategoryGap={2}>
        <XAxis dataKey="label" tickFormatter={formatLabel} tick={{ fontSize: 11, fill: "#64748b" }} tickLine={false} axisLine={false} minTickGap={24} />
        <YAxis tickFormatter={(v: number) => formatValue(v)} tick={{ fontSize: 11, fill: "#64748b" }} tickLine={false} axisLine={false} width={80} />
        <ReferenceLine y={0} stroke="#cbd5e1" />
        <Tooltip
          cursor={{ fill: "#f1f5f9" }}
          formatter={(v) => [formatValue(Number(v)), "P&L"]}
          labelFormatter={(l) => formatLabel(String(l))}
          contentStyle={{ fontSize: 12, borderRadius: 6, borderColor: "#e2e8f0" }}
        />
        <Bar dataKey="value" radius={2} maxBarSize={28}>
          {data.map((d) => (
            <Cell key={d.label} fill={d.value >= 0 ? PROFIT : LOSS} />
          ))}
        </Bar>
      </BarChart>
    </ResponsiveContainer>
  );
}

import type { Dashboard, PeriodPnl } from "../api/types";
import { toNumber } from "../utils/format";

export interface TimePoint {
  /** yyyy-MM-dd */
  time: string;
  value: number;
}

export interface BarPoint {
  label: string;
  value: number;
}

/** Cumulative realized P&L per day (the equity curve without deposits). */
export function cumulativePnlSeries(d: Dashboard): TimePoint[] {
  return d.equityCurve.map((p) => ({ time: p.date, value: toNumber(p.cumulativePnl) }));
}

/** Underwater curve: distance of cumulative P&L below its running peak (0 or negative). */
export function drawdownSeries(d: Dashboard): TimePoint[] {
  let peak = 0;
  return d.equityCurve.map((p) => {
    const v = toNumber(p.cumulativePnl);
    peak = Math.max(peak, v);
    return { time: p.date, value: v - peak };
  });
}

export function periodBars(rows: PeriodPnl[]): BarPoint[] {
  return rows.map((r) => ({ label: r.period, value: toNumber(r.pnl) }));
}

export interface OutcomeSlice {
  name: "Wins" | "Losses" | "Breakeven";
  value: number;
}

export function outcomeSlices(d: Dashboard): OutcomeSlice[] {
  const t = d.trades;
  return [
    { name: "Wins" as const, value: t.winningTrades },
    { name: "Losses" as const, value: t.losingTrades },
    { name: "Breakeven" as const, value: t.breakevenTrades },
  ].filter((s) => s.value > 0);
}

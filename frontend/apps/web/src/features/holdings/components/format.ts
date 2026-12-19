import { formatMoney } from "@tradedash/core";

/** "+12.5%" / "-3.0%" / "–". */
export function formatSignedPercent(value: number | null): string {
  if (value === null) return "–";
  const sign = value > 0 ? "+" : "";
  return `${sign}${value.toFixed(1)}%`;
}

/** "+39.00 € (+7.4%)" like a broker portfolio grid. */
export function formatPnl(pnl: number | null, percent: number | null, currency: string | null): string {
  if (pnl === null || currency === null) return "–";
  return `${formatMoney(pnl, currency, true)} (${formatSignedPercent(percent)})`;
}

/** Profit green, loss red, flat or unknown neutral. */
export function pnlTone(value: number | null): "good" | "bad" | "neutral" {
  if (value === null || value === 0) return "neutral";
  return value > 0 ? "good" : "bad";
}

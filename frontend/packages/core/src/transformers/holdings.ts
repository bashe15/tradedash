import type { OpenPosition } from "../api/types";
import { toNumber } from "../utils/format";

/** Options get their own section; everything else (stocks, ETFs, ...) is listed as shares. */
export type HoldingGroupKey = "SHARES" | "OPTIONS";

export interface Holding {
  key: string;
  position: OpenPosition;
  group: HoldingGroupKey;
  quantity: number;
  avgPrice: number;
  /** null until a sync reports the broker's mark price. */
  currentPrice: number | null;
  marketValue: number | null;
  pnl: number | null;
  /** Percent, e.g. 12.5 for +12.5 %. */
  pnlPercent: number | null;
  /** Share of the total market value, 0..1; null without a mark. */
  weight: number | null;
}

export interface HoldingTotals {
  marketValue: number;
  costBasis: number;
  pnl: number;
  /** Percent of the cost basis of the priced positions; null when nothing is priced. */
  pnlPercent: number | null;
  /** Positions without a mark price (left out of the totals). */
  unpriced: number;
}

export interface HoldingGroup {
  key: HoldingGroupKey;
  label: string;
  holdings: Holding[];
  totals: HoldingTotals;
}

export interface HoldingsSummary {
  /** The base currency of every amount, or null when the accounts mix currencies (totals then are not summed). */
  currency: string | null;
  groups: HoldingGroup[];
  totals: HoldingTotals | null;
  /** Latest broker pricing date among the positions. */
  pricedAt: string | null;
}

const GROUP_LABELS: Record<HoldingGroupKey, string> = { SHARES: "Stocks & ETFs", OPTIONS: "Options" };

function totalsOf(holdings: Holding[]): HoldingTotals {
  const priced = holdings.filter((h) => h.marketValue !== null);
  const marketValue = priced.reduce((s, h) => s + (h.marketValue ?? 0), 0);
  const costBasis = priced.reduce((s, h) => s + toNumber(h.position.costBasis), 0);
  const pnl = priced.reduce((s, h) => s + (h.pnl ?? 0), 0);
  return {
    marketValue,
    costBasis,
    pnl,
    pnlPercent: priced.length > 0 && costBasis !== 0 ? (pnl / costBasis) * 100 : null,
    unpriced: holdings.length - priced.length,
  };
}

/** Groups open positions into shares and options, largest market value first, with totals per group. */
export function holdingsSummary(positions: OpenPosition[]): HoldingsSummary {
  const currencies = new Set(positions.map((p) => p.currency));
  const currency = currencies.size === 1 ? [...currencies][0]! : null;

  const totalValue = positions.reduce((s, p) => s + (p.marketValue === null ? 0 : Math.abs(toNumber(p.marketValue))), 0);
  const holdings: Holding[] = positions.map((p) => {
    const marketValue = p.marketValue === null ? null : toNumber(p.marketValue);
    return {
      key: `${p.accountId}|${p.ticker}|${p.direction}`,
      position: p,
      group: p.assetClass === "OPTION" ? "OPTIONS" : "SHARES",
      quantity: toNumber(p.quantity) * (p.direction === "SHORT" ? -1 : 1),
      avgPrice: toNumber(p.avgEntryPrice),
      currentPrice: p.markPrice === null ? null : toNumber(p.markPrice),
      marketValue,
      pnl: p.unrealizedPnl === null ? null : toNumber(p.unrealizedPnl),
      pnlPercent: p.unrealizedPnlPercent === null ? null : toNumber(p.unrealizedPnlPercent),
      weight: marketValue === null || totalValue === 0 ? null : Math.abs(marketValue) / totalValue,
    };
  });

  const byValue = (a: Holding, b: Holding) =>
    Math.abs(b.marketValue ?? 0) - Math.abs(a.marketValue ?? 0) || a.position.ticker.localeCompare(b.position.ticker);
  const groups = (["SHARES", "OPTIONS"] as const)
    .map((key) => {
      const list = holdings.filter((h) => h.group === key).sort(byValue);
      return { key, label: GROUP_LABELS[key], holdings: list, totals: totalsOf(list) };
    })
    .filter((g) => g.holdings.length > 0);

  const pricedAt = positions.reduce<string | null>((latest, p) => (p.markedAt && (!latest || p.markedAt > latest) ? p.markedAt : latest), null);
  return { currency, groups, totals: currency ? totalsOf(holdings) : null, pricedAt };
}

const OCC = /^([A-Z0-9.]+)\s+(\d{2})(\d{2})(\d{2})([CP])(\d{5})(\d{3})$/;
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

/** Readable instrument name: OCC option symbols ("TSLA  270115C00500000") become "TSLA 15 Jan 27 500 C". */
export function displayTicker(ticker: string): string {
  const m = OCC.exec(ticker.trim());
  if (!m) return ticker.replace(/\s+/g, " ");
  const [, root, yy, mm, dd, right, whole, fraction] = m;
  const strike = Number(`${whole}.${fraction}`);
  return `${root} ${Number(dd)} ${MONTHS[Number(mm) - 1] ?? mm} ${yy} ${strike} ${right}`;
}

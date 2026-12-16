/** Backend decimals arrive as strings; convert only for display and charts. */
export function toNumber(value: string | null | undefined): number {
  if (value === null || value === undefined || value === "") return 0;
  const n = Number(value);
  return Number.isFinite(n) ? n : 0;
}

const moneyFormats = new Map<string, Intl.NumberFormat>();

export function formatMoney(value: string | number | null | undefined, currency: string, signed = false): string {
  if (value === null || value === undefined) return "–";
  const key = `${currency}|${signed}`;
  let f = moneyFormats.get(key);
  if (!f) {
    f = new Intl.NumberFormat(undefined, {
      style: "currency",
      currency,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
      signDisplay: signed ? "exceptZero" : "auto",
    });
    moneyFormats.set(key, f);
  }
  return f.format(typeof value === "number" ? value : toNumber(value));
}

/** Fractions as percentages: "0.553" -> "55.3%". */
export function formatPercent(value: string | number | null | undefined, digits = 1): string {
  if (value === null || value === undefined) return "–";
  const n = typeof value === "number" ? value : toNumber(value);
  return new Intl.NumberFormat(undefined, {
    style: "percent",
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  }).format(n);
}

export function formatNumber(value: string | number | null | undefined, maxDigits = 4): string {
  if (value === null || value === undefined) return "–";
  const n = typeof value === "number" ? value : toNumber(value);
  return new Intl.NumberFormat(undefined, { maximumFractionDigits: maxDigits }).format(n);
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return "–";
  return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(new Date(iso));
}

export function formatDate(isoDate: string | null | undefined): string {
  if (!isoDate) return "–";
  // Date-only strings are calendar days: format them in UTC so they don't shift a day.
  return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeZone: "UTC" }).format(new Date(isoDate));
}

/** Seconds -> "3d 4h", "2h 5m", "45m", "30s". */
export function formatDuration(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined) return "–";
  const d = Math.floor(seconds / 86400);
  const h = Math.floor((seconds % 86400) / 3600);
  const m = Math.floor((seconds % 3600) / 60);
  if (d > 0) return `${d}d ${h}h`;
  if (h > 0) return `${h}h ${m}m`;
  if (m > 0) return `${m}m`;
  return `${Math.round(seconds)}s`;
}

/** -1, 0 or 1, for colouring P&L. */
export function pnlSign(value: string | number | null | undefined): -1 | 0 | 1 {
  const n = typeof value === "number" ? value : toNumber(value);
  return n > 0 ? 1 : n < 0 ? -1 : 0;
}

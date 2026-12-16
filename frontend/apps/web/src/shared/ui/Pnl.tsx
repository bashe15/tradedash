import { formatMoney, pnlSign } from "@tradedash/core";
import { cn } from "../lib/cn";

/** Money coloured by sign: emerald for profit, rose for loss. The sign is always printed too. */
export function Pnl({ value, currency, className }: { value: string | number | null | undefined; currency: string; className?: string }) {
  const sign = pnlSign(value);
  return (
    <span
      className={cn(
        "tabular-nums",
        sign > 0 && "text-emerald-600",
        sign < 0 && "text-rose-600",
        className,
      )}
    >
      {formatMoney(value, currency, true)}
    </span>
  );
}

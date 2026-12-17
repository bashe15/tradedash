import { formatDate, formatMoney, formatNumber, usePositions } from "@tradedash/core";
import { Badge } from "../../../shared/ui/badge";
import { ErrorBox, Spinner } from "../../../shared/ui/states";

export function OpenPositionsTable({ accountIds }: { accountIds?: string[] }) {
  const positions = usePositions(accountIds);
  if (positions.isPending) return <Spinner />;
  if (positions.isError) return <ErrorBox error={positions.error} />;
  if (positions.data.length === 0) return <p className="text-sm text-slate-500">No open positions.</p>;

  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead className="text-left text-xs text-slate-500">
          <tr>
            <th className="py-2 pr-4 font-medium">Ticker</th>
            <th className="py-2 pr-4 font-medium">Side</th>
            <th className="py-2 pr-4 text-right font-medium">Quantity</th>
            <th className="py-2 pr-4 text-right font-medium">Avg entry</th>
            <th className="py-2 pr-4 text-right font-medium">Cost basis</th>
            <th className="py-2 font-medium">Opened</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {positions.data.map((p) => (
            <tr key={`${p.accountId}-${p.ticker}-${p.direction}`}>
              <td className="py-2 pr-4 font-medium">{p.ticker}</td>
              <td className="py-2 pr-4">
                <Badge tone={p.direction === "LONG" ? "info" : "warn"}>{p.direction}</Badge>
              </td>
              <td className="py-2 pr-4 text-right tabular-nums">{formatNumber(p.quantity)}</td>
              <td className="py-2 pr-4 text-right tabular-nums">{formatMoney(p.avgEntryPrice, p.currency)}</td>
              <td className="py-2 pr-4 text-right tabular-nums">{formatMoney(p.costBasis, p.currency)}</td>
              <td className="py-2 text-slate-600">{formatDate(p.openedAt.slice(0, 10))}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

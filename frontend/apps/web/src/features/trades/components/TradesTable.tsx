import {
  createColumnHelper,
  createSortedRowModel,
  rowSortingFeature,
  sortFn_alphanumeric,
  sortFn_basic,
  tableFeatures,
  useTable,
} from "@tanstack/react-table";
import {
  formatDateTime,
  formatDuration,
  formatMoney,
  formatNumber,
  toNumber,
  type BrokerAccount,
  type ClosedTrade,
} from "@tradedash/core";
import { ArrowDown, ArrowUp, ArrowUpDown } from "lucide-react";
import { useMemo } from "react";
import { Badge } from "../../../shared/ui/badge";
import { Pnl } from "../../../shared/ui/Pnl";

const features = tableFeatures({
  rowSortingFeature,
  sortedRowModel: createSortedRowModel(),
  sortFns: { alphanumeric: sortFn_alphanumeric, basic: sortFn_basic },
});

const col = createColumnHelper<typeof features, ClosedTrade>();

function buildColumns(accountName: (id: string) => string) {
  return col.columns([
    col.accessor("exitTime", { header: "Closed", cell: (c) => formatDateTime(c.getValue()), sortFn: "alphanumeric" }),
    col.accessor("ticker", { header: "Ticker", cell: (c) => <span className="font-medium">{c.getValue()}</span>, sortFn: "alphanumeric" }),
    col.accessor("direction", {
      header: "Side",
      cell: (c) => <Badge tone={c.getValue() === "LONG" ? "info" : "warn"}>{c.getValue()}</Badge>,
      enableSorting: false,
    }),
    col.accessor((t) => toNumber(t.quantity), { id: "quantity", header: "Qty", cell: (c) => formatNumber(c.getValue()), sortFn: "basic" }),
    col.accessor((t) => toNumber(t.avgEntryPrice), {
      id: "entry",
      header: "Avg entry",
      cell: (c) => formatMoney(c.getValue(), c.row.original.currency),
      sortFn: "basic",
    }),
    col.accessor((t) => toNumber(t.avgExitPrice), {
      id: "exit",
      header: "Avg exit",
      cell: (c) => formatMoney(c.getValue(), c.row.original.currency),
      sortFn: "basic",
    }),
    col.accessor((t) => toNumber(t.fees), {
      id: "fees",
      header: "Fees",
      cell: (c) => formatMoney(c.getValue(), c.row.original.currency),
      sortFn: "basic",
    }),
    col.accessor((t) => toNumber(t.realizedPnl), {
      id: "pnl",
      header: "P&L",
      cell: (c) => <Pnl value={c.row.original.realizedPnl} currency={c.row.original.currency} className="font-medium" />,
      sortFn: "basic",
    }),
    col.accessor("holdingSeconds", { header: "Held", cell: (c) => formatDuration(c.getValue()), sortFn: "basic" }),
    col.accessor("accountId", { header: "Account", cell: (c) => accountName(c.getValue()), enableSorting: false }),
  ]);
}

const numeric = new Set(["quantity", "entry", "exit", "fees", "pnl", "holdingSeconds"]);

/** Client-side sorting of the loaded page; filters and paging are done by the API. */
export function TradesTable({ trades, accounts }: { trades: ClosedTrade[]; accounts: BrokerAccount[] }) {
  const columns = useMemo(() => {
    const names = new Map(accounts.map((a) => [a.id, a.alias]));
    return buildColumns((id) => names.get(id) ?? "–");
  }, [accounts]);

  const table = useTable({
    features,
    columns,
    data: trades,
    getRowId: (t) => `${t.accountId}:${t.id}`,
  });

  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead className="text-left text-xs text-slate-500">
          {table.getHeaderGroups().map((group) => (
            <tr key={group.id} className="border-b border-slate-200">
              {group.headers.map((header) => {
                const sorted = header.column.getIsSorted();
                const canSort = header.column.getCanSort();
                return (
                  <th
                    key={header.id}
                    className={`whitespace-nowrap px-3 py-2 font-medium ${numeric.has(header.column.id) ? "text-right" : ""}`}
                    aria-sort={sorted === "asc" ? "ascending" : sorted === "desc" ? "descending" : undefined}
                  >
                    {canSort ? (
                      <button className="inline-flex items-center gap-1 hover:text-slate-900" onClick={header.column.getToggleSortingHandler()}>
                        <table.FlexRender header={header} />
                        {sorted === "asc" ? <ArrowUp className="size-3" /> : sorted === "desc" ? <ArrowDown className="size-3" /> : <ArrowUpDown className="size-3 opacity-40" />}
                      </button>
                    ) : (
                      <table.FlexRender header={header} />
                    )}
                  </th>
                );
              })}
            </tr>
          ))}
        </thead>
        <tbody className="divide-y divide-slate-100">
          {table.getRowModel().rows.map((row) => (
            <tr key={row.id} className="hover:bg-slate-50">
              {row.getAllCells().map((cell) => (
                <td key={cell.id} className={`whitespace-nowrap px-3 py-2 ${numeric.has(cell.column.id) ? "text-right tabular-nums" : ""}`}>
                  <table.FlexRender cell={cell} />
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

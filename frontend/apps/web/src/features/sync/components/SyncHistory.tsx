import { formatDateTime, useSyncRuns } from "@tradedash/core";
import { Badge } from "../../../shared/ui/badge";
import { ErrorBox, Spinner } from "../../../shared/ui/states";

export function SyncHistory({ accountId }: { accountId: string }) {
  const runs = useSyncRuns(accountId, 5);
  if (runs.isPending) return <Spinner />;
  if (runs.isError) return <ErrorBox error={runs.error} />;
  if (runs.data.length === 0) return <p className="text-sm text-slate-500">Never synced.</p>;

  return (
    <ul className="divide-y divide-slate-100 text-sm">
      {runs.data.map((r) => (
        <li key={r.id} className="flex items-start justify-between gap-3 py-2">
          <span className="text-slate-600">{formatDateTime(r.startedAt)}</span>
          <span className="text-right">
            {r.status === "SUCCEEDED" && (
              <Badge tone="good">
                {r.recordsInserted} new / {r.recordsFetched}
              </Badge>
            )}
            {r.status === "RUNNING" && <Badge tone="info">Running</Badge>}
            {r.status === "FAILED" && <Badge tone="bad">Failed</Badge>}
            {r.errorMessage && <span className="mt-1 block max-w-xs text-xs text-rose-700">{r.errorMessage}</span>}
          </span>
        </li>
      ))}
    </ul>
  );
}

import { useAccounts, useBrokers, useSyncAll, type SyncAllResult } from "@tradedash/core";
import { Loader2, RefreshCw, X } from "lucide-react";
import { useState } from "react";
import { Badge } from "../../../shared/ui/badge";
import { Button } from "../../../shared/ui/button";
import { ErrorBox } from "../../../shared/ui/states";

/** Syncs every account. The request waits for the brokers, which can take from seconds to several minutes. */
export function SyncButton() {
  const sync = useSyncAll();
  const [open, setOpen] = useState(false);

  return (
    <div className="relative">
      <Button
        onClick={() => {
          setOpen(true);
          sync.mutate(undefined);
        }}
        disabled={sync.isPending}
      >
        {sync.isPending ? <Loader2 className="size-4 animate-spin" /> : <RefreshCw className="size-4" />}
        {sync.isPending ? "Syncing…" : "Sync all"}
      </Button>
      {open && !sync.isIdle && (
        <div className="absolute right-0 z-20 mt-2 w-96 rounded-lg border border-slate-200 bg-white p-4 shadow-lg">
          <div className="mb-2 flex items-center justify-between">
            <span className="text-sm font-semibold">Sync</span>
            <button className="text-slate-400 hover:text-slate-700" onClick={() => setOpen(false)} aria-label="Close">
              <X className="size-4" />
            </button>
          </div>
          {sync.isPending && <p className="text-sm text-slate-500">Fetching from your brokers. This can take a few minutes for rate-limited brokers or long histories.</p>}
          {sync.isError && <ErrorBox error={sync.error} />}
          {sync.data && <SyncSummary result={sync.data} />}
        </div>
      )}
    </div>
  );
}

function SyncSummary({ result }: { result: SyncAllResult }) {
  const accounts = useAccounts();
  const brokers = useBrokers();
  const accountName = (id: string) => accounts.data?.find((a) => a.id === id)?.alias;
  const brokerName = (type: string) => brokers.data?.find((b) => b.type === type)?.displayName ?? type;
  if (result.runs.length === 0 && result.skipped.length === 0) {
    return <p className="text-sm text-slate-500">No accounts to sync. Add one under Accounts.</p>;
  }
  return (
    <ul className="space-y-2 text-sm">
      {result.runs.map((r) => (
        <li key={r.id} className="flex items-start justify-between gap-2">
          <span className="text-slate-600">
            {accountName(r.accountId) ?? brokerName(r.broker)}
            {accountName(r.accountId) && <span className="block text-xs text-slate-400">{brokerName(r.broker)}</span>}
          </span>
          {r.status === "SUCCEEDED" ? (
            <Badge tone="good">
              {r.recordsInserted} new of {r.recordsFetched}
            </Badge>
          ) : (
            <span className="text-right">
              <Badge tone="bad">Failed</Badge>
              {r.errorMessage && <span className="mt-1 block text-xs text-rose-700">{r.errorMessage}</span>}
            </span>
          )}
        </li>
      ))}
      {result.skipped.map((s) => (
        <li key={s.accountId} className="flex items-start justify-between gap-2">
          <span className="text-slate-600">{accountName(s.accountId) ?? "Skipped"}</span>
          <span className="text-right text-xs text-amber-800">{s.message}</span>
        </li>
      ))}
    </ul>
  );
}

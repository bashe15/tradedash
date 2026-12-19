import { formatDate, useBroker, useSyncAccount, type BrokerAccount } from "@tradedash/core";
import { Loader2, RefreshCw } from "lucide-react";
import { Badge } from "../../../shared/ui/badge";
import { Button } from "../../../shared/ui/button";
import { Card, CardContent } from "../../../shared/ui/card";
import { ErrorBox } from "../../../shared/ui/states";
import { SyncHistory } from "../../sync/components/SyncHistory";
import { CredentialsPanel } from "./CredentialsPanel";

export function AccountCard({ account }: { account: BrokerAccount }) {
  const sync = useSyncAccount(account.id);
  const broker = useBroker(account.brokerType);
  const canSync = broker?.syncSupported ?? false;

  return (
    <Card>
      <CardContent className="space-y-5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold">{account.alias}</h2>
            <div className="mt-1 flex items-center gap-2 text-xs text-slate-500">
              <Badge>{broker?.displayName ?? account.brokerType}</Badge>
              <span>{account.baseCurrency}</span>
              <span>Added {formatDate(account.createdAt.slice(0, 10))}</span>
            </div>
          </div>
          <Button variant="outline" size="sm" disabled={!canSync || sync.isPending} onClick={() => sync.mutate(undefined)} title={canSync ? undefined : "No sync adapter for this broker yet"}>
            {sync.isPending ? <Loader2 className="size-4 animate-spin" /> : <RefreshCw className="size-4" />}
            {sync.isPending ? "Syncing…" : "Sync now"}
          </Button>
        </div>
        {sync.isPending && (
          <p className="text-xs text-slate-500">
            Fetching from {broker?.displayName ?? "the broker"}. This can take a few minutes for rate-limited brokers or long histories.
          </p>
        )}
        {sync.isError && <ErrorBox error={sync.error} />}

        <div className="grid gap-6 lg:grid-cols-2">
          <section>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Credentials</h3>
            <CredentialsPanel account={account} />
          </section>
          <section>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Recent syncs</h3>
            <SyncHistory accountId={account.id} />
          </section>
        </div>
      </CardContent>
    </Card>
  );
}

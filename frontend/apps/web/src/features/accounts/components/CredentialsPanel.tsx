import { formatDate, formatDateTime, useCredentials, useDeleteCredentials, useSaveCredentials, type BrokerAccount } from "@tradedash/core";
import { KeyRound } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Badge } from "../../../shared/ui/badge";
import { Button } from "../../../shared/ui/button";
import { Input, Label } from "../../../shared/ui/form";
import { ErrorBox, Spinner } from "../../../shared/ui/states";

/** Shows the masked stored token and lets the user replace or remove it. The token is never read back. */
export function CredentialsPanel({ account }: { account: BrokerAccount }) {
  const creds = useCredentials(account.id);
  const [editing, setEditing] = useState(false);

  if (creds.isPending) return <Spinner />;
  if (creds.isError) return <ErrorBox error={creds.error} />;

  if (!creds.data || editing) {
    return <CredentialsForm account={account} onDone={() => setEditing(false)} canCancel={!!creds.data} />;
  }

  const c = creds.data;
  return (
    <div className="space-y-2 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        <KeyRound className="size-4 text-slate-400" aria-hidden />
        <span className="font-mono">{c.tokenHint}</span>
        {c.queryId && <span className="text-slate-500">Query {c.queryId}</span>}
        {c.expired ? (
          <Badge tone="bad">Expired</Badge>
        ) : c.expiresSoon ? (
          <Badge tone="warn">Expires in {c.daysUntilExpiry} days</Badge>
        ) : (
          <Badge tone="good">Valid until {formatDate(c.tokenExpiresOn)}</Badge>
        )}
      </div>
      <p className="text-xs text-slate-500">Updated {formatDateTime(c.updatedAt)}</p>
      <div className="flex gap-2">
        <Button variant="outline" size="sm" onClick={() => setEditing(true)}>
          Replace token
        </Button>
        <DeleteCredentialsButton accountId={account.id} />
      </div>
    </div>
  );
}

function DeleteCredentialsButton({ accountId }: { accountId: string }) {
  const del = useDeleteCredentials(accountId);
  const [confirming, setConfirming] = useState(false);
  if (!confirming) {
    return (
      <Button variant="ghost" size="sm" onClick={() => setConfirming(true)}>
        Remove
      </Button>
    );
  }
  return (
    <span className="flex items-center gap-2">
      <Button variant="destructive" size="sm" disabled={del.isPending} onClick={() => del.mutate()}>
        Remove token
      </Button>
      <Button variant="ghost" size="sm" onClick={() => setConfirming(false)}>
        Cancel
      </Button>
    </span>
  );
}

function CredentialsForm({ account, onDone, canCancel }: { account: BrokerAccount; onDone: () => void; canCancel: boolean }) {
  const save = useSaveCredentials(account.id);
  const [token, setToken] = useState("");
  const [queryId, setQueryId] = useState("");
  const [expiresOn, setExpiresOn] = useState("");
  const isIbkr = account.brokerType === "IBKR";

  function submit(e: FormEvent) {
    e.preventDefault();
    save.mutate(
      { token: token.trim(), queryId: queryId.trim() || undefined, tokenExpiresOn: expiresOn },
      {
        onSuccess: () => {
          setToken("");
          onDone();
        },
      },
    );
  }

  return (
    <form onSubmit={submit} className="space-y-3">
      <div className="grid gap-3 sm:grid-cols-3">
        <div>
          <Label htmlFor={`tok-${account.id}`}>{isIbkr ? "Flex token" : "API token"}</Label>
          <Input id={`tok-${account.id}`} type="password" autoComplete="off" required value={token} onChange={(e) => setToken(e.target.value)} />
        </div>
        {isIbkr && (
          <div>
            <Label htmlFor={`qid-${account.id}`}>Activity Flex Query ID</Label>
            <Input id={`qid-${account.id}`} required maxLength={64} inputMode="numeric" value={queryId} onChange={(e) => setQueryId(e.target.value)} />
          </div>
        )}
        <div>
          <Label htmlFor={`exp-${account.id}`}>Token expires on</Label>
          <Input id={`exp-${account.id}`} type="date" required value={expiresOn} onChange={(e) => setExpiresOn(e.target.value)} />
        </div>
      </div>
      <p className="text-xs text-slate-500">The token is encrypted on the server and never shown again.</p>
      <div className="flex gap-2">
        <Button type="submit" size="sm" disabled={save.isPending}>
          Save credentials
        </Button>
        {canCancel && (
          <Button type="button" variant="ghost" size="sm" onClick={onDone}>
            Cancel
          </Button>
        )}
      </div>
      {save.isError && <ErrorBox error={save.error} />}
    </form>
  );
}

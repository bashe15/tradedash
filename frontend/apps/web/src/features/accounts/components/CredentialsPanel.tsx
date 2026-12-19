import {
  formatDate,
  formatDateTime,
  useBroker,
  useCredentials,
  useDeleteCredentials,
  useSaveCredentials,
  type Broker,
  type BrokerAccount,
} from "@tradedash/core";
import { KeyRound } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Badge } from "../../../shared/ui/badge";
import { Button } from "../../../shared/ui/button";
import { Input, Label } from "../../../shared/ui/form";
import { ErrorBox, Spinner } from "../../../shared/ui/states";

/**
 * Shows the masked stored secrets and lets the user replace or remove them. Secrets are never read back.
 * The fields come from the broker's description (GET /api/brokers), so this works for every broker.
 */
export function CredentialsPanel({ account }: { account: BrokerAccount }) {
  const creds = useCredentials(account.id);
  const broker = useBroker(account.brokerType);
  const [editing, setEditing] = useState(false);

  if (creds.isPending || !broker) return <Spinner />;
  if (creds.isError) return <ErrorBox error={creds.error} />;

  if (!creds.data || editing) {
    return <CredentialsForm account={account} broker={broker} onDone={() => setEditing(false)} canCancel={!!creds.data} />;
  }

  const c = creds.data;
  const label = (key: string) => broker.credentialFields.find((f) => f.key === key)?.label ?? key;
  return (
    <div className="space-y-2 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        <KeyRound className="size-4 text-slate-400" aria-hidden />
        {Object.entries(c.secretHints).map(([key, hint]) => (
          <span key={key} title={label(key)} className="font-mono">
            {hint}
          </span>
        ))}
        {Object.entries(c.settings).map(([key, value]) => (
          <span key={key} className="text-slate-500">
            {label(key)} {value}
          </span>
        ))}
        {!broker.expiryRequired || c.expiresOn == null ? (
          <Badge tone="good">Saved</Badge>
        ) : c.expired ? (
          <Badge tone="bad">Expired</Badge>
        ) : c.expiresSoon ? (
          <Badge tone="warn">Expires in {c.daysUntilExpiry} days</Badge>
        ) : (
          <Badge tone="good">Valid until {formatDate(c.expiresOn)}</Badge>
        )}
      </div>
      <p className="text-xs text-slate-500">Updated {formatDateTime(c.updatedAt)}</p>
      <div className="flex gap-2">
        <Button variant="outline" size="sm" onClick={() => setEditing(true)}>
          Replace credentials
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
        Remove credentials
      </Button>
      <Button variant="ghost" size="sm" onClick={() => setConfirming(false)}>
        Cancel
      </Button>
    </span>
  );
}

function CredentialsForm({
  account,
  broker,
  onDone,
  canCancel,
}: {
  account: BrokerAccount;
  broker: Broker;
  onDone: () => void;
  canCancel: boolean;
}) {
  const save = useSaveCredentials(account.id);
  const [values, setValues] = useState<Record<string, string>>({});
  const [expiresOn, setExpiresOn] = useState("");

  function submit(e: FormEvent) {
    e.preventDefault();
    const pick = (secret: boolean) =>
      Object.fromEntries(
        broker.credentialFields
          .filter((f) => f.secret === secret)
          .map((f) => [f.key, (values[f.key] ?? "").trim()] as const)
          .filter(([, v]) => v !== ""),
      );
    save.mutate(
      { secrets: pick(true), settings: pick(false), expiresOn: broker.expiryRequired ? expiresOn || null : null },
      {
        onSuccess: () => {
          setValues({});
          onDone();
        },
      },
    );
  }

  return (
    <form onSubmit={submit} className="space-y-3">
      <div className="grid gap-3 sm:grid-cols-3">
        {broker.credentialFields.map((f) => (
          <div key={f.key}>
            <Label htmlFor={`${f.key}-${account.id}`}>{f.label}</Label>
            <Input
              id={`${f.key}-${account.id}`}
              type={f.secret ? "password" : "text"}
              autoComplete="off"
              required={f.required}
              maxLength={f.maxLength}
              value={values[f.key] ?? ""}
              onChange={(e) => setValues((v) => ({ ...v, [f.key]: e.target.value }))}
            />
            {f.help && <p className="mt-1 text-xs text-slate-500">{f.help}</p>}
          </div>
        ))}
        {broker.expiryRequired && (
          <div>
            <Label htmlFor={`exp-${account.id}`}>Expires on</Label>
            <Input id={`exp-${account.id}`} type="date" required value={expiresOn} onChange={(e) => setExpiresOn(e.target.value)} />
            {broker.expiryHelp && <p className="mt-1 text-xs text-slate-500">{broker.expiryHelp}</p>}
          </div>
        )}
      </div>
      <p className="text-xs text-slate-500">Secrets are encrypted on the server and never shown again.</p>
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

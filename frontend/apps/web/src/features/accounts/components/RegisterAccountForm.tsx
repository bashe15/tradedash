import { useBrokers, useRegisterAccount, type BrokerType } from "@tradedash/core";
import { useState, type FormEvent } from "react";
import { Button } from "../../../shared/ui/button";
import { Input, Label, Select } from "../../../shared/ui/form";
import { ErrorBox } from "../../../shared/ui/states";

/** The broker list comes from GET /api/brokers, so a new broker shows up here without a frontend change. */
export function RegisterAccountForm({ onDone }: { onDone?: () => void }) {
  const register = useRegisterAccount();
  const brokers = useBrokers();
  const [chosen, setChosen] = useState<BrokerType | undefined>();
  const [alias, setAlias] = useState("");
  const [baseCurrency, setBaseCurrency] = useState("EUR");
  const brokerType = chosen ?? brokers.data?.[0]?.type;
  const broker = brokers.data?.find((b) => b.type === brokerType);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!brokerType) return;
    register.mutate(
      { brokerType, alias: alias.trim(), baseCurrency: baseCurrency.trim().toUpperCase() },
      {
        onSuccess: () => {
          setAlias("");
          onDone?.();
        },
      },
    );
  }

  return (
    <form onSubmit={submit} className="grid gap-4 sm:grid-cols-[1fr_1fr_120px_auto] sm:items-end">
      <div>
        <Label htmlFor="acc-broker">Broker</Label>
        <Select
          id="acc-broker"
          value={brokerType ?? ""}
          disabled={!brokers.data}
          onChange={(e) => setChosen(e.target.value as BrokerType)}
        >
          {brokers.data?.map((b) => (
            <option key={b.type} value={b.type}>
              {b.displayName}
              {b.syncSupported ? "" : " (sync not available yet)"}
            </option>
          ))}
        </Select>
      </div>
      <div>
        <Label htmlFor="acc-alias">Name</Label>
        <Input id="acc-alias" required maxLength={128} placeholder={broker ? `${broker.displayName} main` : undefined} value={alias} onChange={(e) => setAlias(e.target.value)} />
      </div>
      <div>
        <Label htmlFor="acc-ccy">Base currency</Label>
        <Input id="acc-ccy" required pattern="[A-Za-z]{3}" maxLength={3} value={baseCurrency} onChange={(e) => setBaseCurrency(e.target.value)} />
      </div>
      <Button type="submit" disabled={register.isPending || !brokerType}>
        Add account
      </Button>
      {(register.isError || brokers.isError) && (
        <div className="sm:col-span-4">
          <ErrorBox error={register.error ?? brokers.error} />
        </div>
      )}
    </form>
  );
}

import { useRegisterAccount, type BrokerType } from "@tradedash/core";
import { useState, type FormEvent } from "react";
import { Button } from "../../../shared/ui/button";
import { Input, Label, Select } from "../../../shared/ui/form";
import { ErrorBox } from "../../../shared/ui/states";

export function RegisterAccountForm({ onDone }: { onDone?: () => void }) {
  const register = useRegisterAccount();
  const [brokerType, setBrokerType] = useState<BrokerType>("IBKR");
  const [alias, setAlias] = useState("");
  const [baseCurrency, setBaseCurrency] = useState("EUR");

  function submit(e: FormEvent) {
    e.preventDefault();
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
        <Select id="acc-broker" value={brokerType} onChange={(e) => setBrokerType(e.target.value as BrokerType)}>
          <option value="IBKR">Interactive Brokers</option>
          <option value="TRADING_212">Trading 212 (sync not available yet)</option>
        </Select>
      </div>
      <div>
        <Label htmlFor="acc-alias">Name</Label>
        <Input id="acc-alias" required maxLength={128} placeholder="IBKR main" value={alias} onChange={(e) => setAlias(e.target.value)} />
      </div>
      <div>
        <Label htmlFor="acc-ccy">Base currency</Label>
        <Input id="acc-ccy" required pattern="[A-Za-z]{3}" maxLength={3} value={baseCurrency} onChange={(e) => setBaseCurrency(e.target.value)} />
      </div>
      <Button type="submit" disabled={register.isPending}>
        Add account
      </Button>
      {register.isError && (
        <div className="sm:col-span-4">
          <ErrorBox error={register.error} />
        </div>
      )}
    </form>
  );
}

import { useAccounts, useBrokers } from "@tradedash/core";
import { Button } from "./button";
import { Input, Label, Select } from "./form";
import { useStatsFilter } from "../hooks/useStatsFilter";

function isoDaysAgo(days: number) {
  const d = new Date();
  d.setDate(d.getDate() - days);
  return d.toISOString().slice(0, 10);
}

const presets = [
  { label: "30D", days: 30 },
  { label: "90D", days: 90 },
  { label: "1Y", days: 365 },
];

/** Account + date range, shared by the dashboard and trades pages (stored in the URL). */
export function FilterBar() {
  const { filter, account, update } = useStatsFilter();
  const accounts = useAccounts();
  const brokers = useBrokers();

  return (
    <div className="flex flex-wrap items-end gap-3">
      <div className="w-56">
        <Label htmlFor="f-account">Account</Label>
        <Select id="f-account" value={account} onChange={(e) => update({ account: e.target.value })}>
          <option value="">All accounts</option>
          {accounts.data?.map((a) => (
            <option key={a.id} value={a.id}>
              {a.alias} ({brokers.data?.find((b) => b.type === a.brokerType)?.displayName ?? a.brokerType})
            </option>
          ))}
        </Select>
      </div>
      <div>
        <Label htmlFor="f-from">From</Label>
        <Input id="f-from" type="date" value={filter.from ?? ""} onChange={(e) => update({ from: e.target.value })} />
      </div>
      <div>
        <Label htmlFor="f-to">To</Label>
        <Input id="f-to" type="date" value={filter.to ?? ""} onChange={(e) => update({ to: e.target.value })} />
      </div>
      <div className="flex gap-1">
        {presets.map((p) => (
          <Button key={p.label} variant="outline" size="sm" onClick={() => update({ from: isoDaysAgo(p.days), to: null })}>
            {p.label}
          </Button>
        ))}
        <Button variant="ghost" size="sm" onClick={() => update({ from: null, to: null })}>
          All time
        </Button>
      </div>
    </div>
  );
}

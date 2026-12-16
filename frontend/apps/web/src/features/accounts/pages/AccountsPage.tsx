import { useAccounts } from "@tradedash/core";
import { Card, CardContent, CardHeader, CardTitle } from "../../../shared/ui/card";
import { EmptyState, ErrorBox, Spinner } from "../../../shared/ui/states";
import { AccountCard } from "../components/AccountCard";
import { RegisterAccountForm } from "../components/RegisterAccountForm";

export function AccountsPage() {
  const accounts = useAccounts();

  return (
    <div className="mx-auto max-w-5xl space-y-6">
      <h1 className="text-xl font-semibold">Broker accounts</h1>

      <Card>
        <CardHeader>
          <CardTitle>Add an account</CardTitle>
        </CardHeader>
        <CardContent>
          <RegisterAccountForm />
        </CardContent>
      </Card>

      {accounts.isPending && <Spinner />}
      {accounts.isError && <ErrorBox error={accounts.error} />}
      {accounts.data?.length === 0 && (
        <EmptyState title="No accounts yet">Add your IBKR account above, then save its Flex token to start syncing.</EmptyState>
      )}
      {accounts.data?.map((a) => <AccountCard key={a.id} account={a} />)}
    </div>
  );
}

import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { lazy } from "react";
import { createBrowserRouter, Navigate, RouterProvider } from "react-router";
import { Layout } from "./Layout";

// One chunk per page, so the charting libraries load only where they are used.
const DashboardPage = lazy(() => import("../features/dashboard/pages/DashboardPage").then((m) => ({ default: m.DashboardPage })));
const TradesPage = lazy(() => import("../features/trades/pages/TradesPage").then((m) => ({ default: m.TradesPage })));
const HoldingsPage = lazy(() => import("../features/holdings/pages/HoldingsPage").then((m) => ({ default: m.HoldingsPage })));
const AccountsPage = lazy(() => import("../features/accounts/pages/AccountsPage").then((m) => ({ default: m.AccountsPage })));

const queryClient = new QueryClient({
  defaultOptions: {
    queries: { staleTime: 60_000, refetchOnWindowFocus: false, retry: 1 },
  },
});

const router = createBrowserRouter([
  {
    element: <Layout />,
    children: [
      { index: true, element: <DashboardPage /> },
      { path: "holdings", element: <HoldingsPage /> },
      { path: "trades", element: <TradesPage /> },
      { path: "accounts", element: <AccountsPage /> },
      { path: "*", element: <Navigate to="/" replace /> },
    ],
  },
]);

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  );
}

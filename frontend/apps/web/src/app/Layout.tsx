import { BarChart3, Briefcase, ListOrdered, Wallet } from "lucide-react";
import { Suspense } from "react";
import { NavLink, Outlet } from "react-router";
import { SyncButton } from "../features/sync/components/SyncButton";
import { cn } from "../shared/lib/cn";
import { Spinner } from "../shared/ui/states";

const nav = [
  { to: "/", label: "Dashboard", icon: BarChart3, end: true },
  { to: "/holdings", label: "Holdings", icon: Briefcase, end: false },
  { to: "/trades", label: "Trades", icon: ListOrdered, end: false },
  { to: "/accounts", label: "Accounts", icon: Wallet, end: false },
];

export function Layout() {
  return (
    <div className="min-h-screen md:grid md:grid-cols-[220px_1fr]">
      <aside className="border-b border-slate-200 bg-slate-900 text-slate-100 md:min-h-screen md:border-b-0">
        <div className="flex items-center gap-2 px-5 py-4 text-lg font-semibold">
          <img src="/favicon.svg" alt="" className="size-7" />
          TradeDash
        </div>
        <nav className="flex gap-1 px-3 pb-3 md:flex-col">
          {nav.map(({ to, label, icon: Icon, end }) => (
            <NavLink
              key={to}
              to={to}
              end={end}
              className={({ isActive }) =>
                cn(
                  "flex items-center gap-2 rounded-md px-3 py-2 text-sm text-slate-300 hover:bg-slate-800 hover:text-white",
                  isActive && "bg-slate-800 text-white",
                )
              }
            >
              <Icon className="size-4" aria-hidden />
              {label}
            </NavLink>
          ))}
        </nav>
      </aside>
      <div className="flex min-w-0 flex-col">
        <header className="flex items-center justify-end gap-3 border-b border-slate-200 bg-white px-6 py-3">
          <SyncButton />
        </header>
        <main className="flex-1 p-6">
          <Suspense fallback={<Spinner />}>
            <Outlet />
          </Suspense>
        </main>
      </div>
    </div>
  );
}

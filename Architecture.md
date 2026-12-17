# System Architecture (`TradeDash`)

## 1. High-Level Overview

**TradeDash** is a self-hosted personal trading analytics and portfolio dashboard. It connects to **Interactive Brokers (IBKR)** and **Trading 212**, ingests historical trades, dividends, and cash transactions, normalizes multi-currency positions into a local **PostgreSQL** database, computes financial performance metrics, and serves an interactive web dashboard (with shared core logic ready for a future React Native mobile app).

---

## 2. Container & Deployment Topology

The system runs as **three isolated Docker containers** communicating over a private Docker bridge network (`tradedash-net`), orchestrated via a root `docker-compose.yml`:

```text
                        ┌─────────────────────────────────────────┐
                        │           Host Machine (Local)          │
                        │                                         │
  Browser ──────────────┼──▶ :3000 ──▶ [ tradedash-frontend ]     │
  (http://localhost:3000)│             (Nginx Alpine + React SPA) │
                        │                     │                   │
                        │              /api/* │ (Reverse Proxy)   │
                        │                     ▼                   │
                        │            [ tradedash-backend ]        │
                        │            (Kotlin + Ktor + Koin)      │
                        │               │              │          │
                        │        R2DBC  │              │ HTTPS    │
                        │               ▼              ▼          │
                        │    [ tradedash-postgres ]  External     │
                        │    (PostgreSQL 16 + Vol)   Brokers      │
                        └──────────────────────────────┼──────────┘
                                                       │
                                       ┌───────────────┴───────────────┐
                                       ▼                               ▼
                            [ IBKR Flex Web Service ]       [ Trading 212 Public API ]
```

| Container Name | Base Image (Runtime) | Exposed Port | Responsibility |
| :--- | :--- | :--- | :--- |
| **`tradedash-frontend`** | `nginx:1.27-alpine` | `3000:80` | Serves the compiled React SPA and proxies `/api/*` requests to `backend:8080` to avoid CORS issues. |
| **`tradedash-backend`** | `eclipse-temurin:21-jre-alpine` | `8080` (internal) | Executes Hexagonal domain logic, schedules/triggers broker syncs, computes P&L metrics, and exposes REST + OpenAPI endpoints. |
| **`tradedash-postgres`** | `postgres:16-alpine` | `5432` (internal/dev) | Stores normalized executions, matched trade lots, dividends, FX rates, and sync audit logs on a persistent Docker volume. |

---

## 3. Backend Architecture (Hexagonal / Ports & Adapters)

The backend is built in **Kotlin (JVM 21)** with **Ktor** (Netty), **Koin** for dependency injection, **Exposed** over R2DBC for PostgreSQL, and **Kotlin Coroutines (`suspend` / `Flow`)**, strictly enforcing dependency inversion:

```text
[ Inbound Adapters ] ──────▶ [ Application Layer ] ──────▶ [ Domain Layer ]
  • REST Controllers           • Use Cases (suspend)         • Pure Models (Trade, Lot, Money)
  • Sync Scheduler             • Inbound/Outbound Ports      • FIFO/LIFO PnL Matcher
  • Manual CSV Upload                                        • Metrics Engine (Sharpe, Drawdown)
                                      ▲
                                      │ (Implements Outbound Ports)
                             [ Outbound Adapters ]
                               • PostgreSQL (R2DBC + Flyway)
                               • IBKR Flex XML Client
                               • Trading 212 REST/CSV Client
```

### Core Financial & Domain Rules
* **Zero Framework Leakage**: The `domain` package has zero imports from Ktor, Koin, Exposed, R2DBC, or serialization libraries.
* **Exact Arithmetic**: All prices, quantities, commissions, and FX rates use `java.math.BigDecimal` with `RoundingMode.HALF_EVEN`.
* **Idempotent Ingestion**: Every execution is stored with a unique composite key `(broker, external_execution_id)` so overlapping date-range syncs never duplicate trades.
* **Multi-Currency Normalization**: Every trade records its native currency (`original_currency`, `original_price`, `original_fee`) alongside the FX rate to the user's reporting currency (`base_currency`, e.g., `EUR` or `USD`).

---

## 4. Broker Ingestion Workflows

### A. Interactive Brokers (IBKR Flex Web Service)
1. **Trigger Request**: Backend calls `SendRequest` with the Flex token and query ID stored (encrypted) for the account in `broker_credentials` (`v=3`).
2. **Receive Reference Code**: IBKR responds with XML containing `<ReferenceCode>`.
3. **Poll Statement**: Backend polls `GetStatement` with exponential backoff (handling status `1019` *"Statement generation in progress"* and respecting IBKR's 1 req/sec, 10 req/min pacing rules).
4. **Parse & Normalize**: Jackson XML parses `<Trade>`, `<CashTransaction>`, and `<OpenPosition>` tags into domain entities.

### B. Trading 212 Public API (`v0`)
1. **Authenticate**: Sends `Authorization: Basic Base64(API_KEY:API_SECRET)` to `live.trading212.com` (or `demo.trading212.com`).
2. **Export / Paginate**: Requests a CSV history export via `POST /api/v0/equity/history/exports` (or paginates `/orders`, `/dividends`, `/transactions`) while honoring HTTP `429` rate-limit headers.
3. **Normalize**: Maps Trading 212 order types (`Market buy`, `Limit sell`, `Dividend`) and currency conversions into unified domain models.

---

## 5. Database Schema Overview (`PostgreSQL 16`)

Managed deterministically via **Flyway** migrations (`backend/src/main/resources/db/migration/`):

* **`broker_accounts`**: Connected broker profiles (`id`, `broker_type`, `account_alias`, `base_currency`, `created_at`).
* **`executions`**: Raw normalized fills/orders (`id`, `account_id`, `broker`, `external_execution_id`, `ticker`, `isin`, `asset_class`, `side`, `quantity`, `price`, `fee`, `original_currency`, `fx_rate_to_base`, `executed_at`). *Unique index on `(broker, external_execution_id)`.*
* **`closed_trades`**: FIFO-matched round-trip positions (`id`, `account_id`, `ticker`, `entry_time`, `exit_time`, `quantity`, `avg_entry_price`, `avg_exit_price`, `total_fees_base`, `realized_pnl_base`, `holding_duration_seconds`).
* **`cash_transactions`**: Dividends, withholding taxes, deposits, withdrawals, and interest (`id`, `account_id`, `broker`, `external_tx_id`, `tx_type`, `ticker`, `amount_original`, `currency`, `amount_base`, `settled_at`).
* **`sync_runs`**: Audit log of every ingestion run (`id`, `broker`, `status`, `records_fetched`, `records_inserted`, `error_message`, `started_at`, `finished_at`).

---

## 6. Frontend Architecture (Web + Mobile Ready Monorepo)

Structured with **`pnpm` workspaces** and **Turborepo**:

* **`packages/core` (`@tradedash/core`)**: 100% platform-agnostic TypeScript package (no `window`, `document`, or DOM elements). Contains:
  * Auto-generated OpenAPI TypeScript client & DTOs (generated from `backend/openapi.yaml`).
  * TanStack Query hooks (`useDashboardMetrics`, `useTrades`, `useTriggerSync`).
  * Chart data transformers (converting raw P&L series into equity curves, drawdown series, and win/loss buckets).
* **`apps/web`**: React + Vite + Tailwind CSS + shadcn/ui + TradingView Lightweight Charts (equity/drawdown) + Recharts (breakdowns).
* **`apps/mobile`**: Expo (React Native) workspace pre-wired to consume `@tradedash/core` directly.
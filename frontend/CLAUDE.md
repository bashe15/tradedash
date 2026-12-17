# Frontend Engineering Guidelines (`frontend/`)

## Role & Context
You are building the frontend client for a personal trading analytics and portfolio dashboard. It consumes the backend REST API (backed by OpenAPI 3) to trigger broker syncs (IBKR & Trading 212), display KPI summary metrics, render interactive financial charts, and provide a filterable trade log.

The codebase **must** be architected as a monorepo so business logic, API clients, state management, and data transformers are shared cleanly between the **React Web** app today and a **React Native (Expo)** mobile app in the future.

---

## Tech Stack & Monorepo Structure
- **Package Manager & Build Orchestration**: `pnpm` workspaces + **Turborepo**.
- **Language**: TypeScript (`strict: true`).
- **Workspace Layout**:
  ```text
  frontend/
  ├── Dockerfile                  # CRITICAL: Multi-stage production Dockerfile for Web (Node build -> Nginx)
  ├── .dockerignore
  ├── nginx.conf                  # SPA routing fallback + reverse proxy rules for /api
  ├── package.json
  ├── pnpm-workspace.yaml
  ├── turbo.json
  ├── packages/
  │   └── core/                   # @tradedash/core — 100% Platform-Agnostic (Web + React Native)
  │       ├── src/
  │       │   ├── api/            # OpenAPI-generated types/client + fetch wrapper
  │       │   ├── hooks/          # TanStack Query (React Query) hooks for metrics, trades, syncs
  │       │   ├── schemas/        # Zod validation schemas
  │       │   ├── transformers/   # Chart data mappers (equity curve, drawdown, daily P&L)
  │       │   └── utils/          # Currency/number/date formatters (Intl / date-fns)
  │       └── package.json
  └── apps/
      ├── web/                    # React + Vite + Tailwind CSS + shadcn/ui
      │   ├── src/
      │   │   ├── components/     # Charts, KPI cards, Trade table, Sync modal
      │   │   ├── pages/          # Dashboard, Trades, Brokers/Settings
      │   │   └── main.tsx
      │   └── package.json
      └── mobile/                 # Expo (React Native) starter workspace consuming @tradedash/core
          └── package.json
  ```

---

## Containerization & Docker Requirements (MANDATORY)

Containerization is a **first-class, critical requirement**. The frontend **must** run as its own standalone Docker container (`tradedash-frontend`), separate from the backend (`tradedash-backend`) and PostgreSQL (`tradedash-postgres`) containers:

1. **`frontend/Dockerfile` (Multi-Stage Build)**:
   - **Stage 1 (`builder`)**: Use `node:22-alpine`, enable `corepack` (`pnpm`), copy lockfile and workspace manifests first for layer caching, install dependencies (`pnpm install --frozen-lockfile`), and build `@tradedash/core` and `apps/web` (`pnpm --filter web build`).
   - **Stage 2 (`runner`)**: Use `nginx:alpine` to serve the compiled static assets from `apps/web/dist`, expose port `80`, and include a container `HEALTHCHECK`.
2. **`frontend/nginx.conf`**:
   - Configure `try_files $uri $uri/ /index.html;` so client-side React Router routes work on page refresh.
   - Configure `/api/` reverse-proxy forwarding to the separate backend container (`http://backend:8080/api/`) over the shared Docker network so the browser avoids CORS issues in production.
3. **`frontend/.dockerignore`**:
   - Exclude `node_modules`, `.turbo`, `dist`, `.git`, and `.env*` files to keep Docker build contexts fast and secure.
4. **Separate Container Orchestration (Root `docker-compose.yml`)**:
   - Ensure the root `docker-compose.yml` defines **three distinct services**:
     1. `postgres` (PostgreSQL 16 with persistent named volume + healthcheck)
     2. `backend` (built from `./backend/Dockerfile`, depends on `postgres` healthy)
     3. `frontend` (built from `./frontend/Dockerfile`, depends on `backend` healthy, exposed on host port `3000:80`)
   - The entire multi-container stack must start cleanly via `docker compose up --build`.

---

## Architectural Rules (Non-Negotiable)
1. **Strict Web / Mobile Separation**:
   - `packages/core` **must never** import `react-dom`, access `window` or `document`, or render HTML/JSX tags (`<div>`, `<span>`). Everything in `@tradedash/core` must run identically in a browser and in React Native's Hermes engine.
   - Keep all UI primitives (Tailwind, shadcn/ui, DOM charting libraries) strictly inside `apps/web`.
2. **Charting Libraries (`apps/web`)**:
   - Use **TradingView Lightweight Charts** (`lightweight-charts`) for time-series financial curves (Cumulative Equity Curve, Underwater Drawdown).
   - Use **Recharts** for categorical/distribution charts (Daily/Monthly P&L bars, Win/Loss distribution, P&L by Ticker & Broker).
3. **Type-Safe API Contract**:
   - Generate TypeScript types directly from the backend's OpenAPI spec (`openapi-typescript` / `orval`) into `packages/core/src/api/`. Never manually duplicate backend DTO interfaces.
4. **Financial Formatting**:
   - Format all monetary amounts using `Intl.NumberFormat` with explicit currency codes (`EUR`, `USD`, etc.) and color-code positive/negative P&L consistently (`emerald` for profit, `rose` for loss).

---

## Development & Verification Workflow
1. Build shared core first: `pnpm --filter @tradedash/core build`.
2. Verify web typecheck and production build: `pnpm --filter web typecheck && pnpm --filter web build`.
3. **Verify Docker Build**: Run `docker build -t tradedash-frontend .` inside `frontend/` to confirm the multi-stage frontend container builds cleanly with zero errors before finishing any feature or milestone.
---

## Current state (first slice)

- `packages/core` (`@tradedash/core`) is consumed as TypeScript source (no build output); `build`/`typecheck` run `tsc --noEmit`.
  API types live in `src/api/schema.d.ts`, generated with `pnpm gen:api` from `../backend/openapi.yaml`. Commit the regenerated file
  whenever the spec changes (the Docker build context is `frontend/` only, so it can't read the backend spec).
- Backend decimals (money, quantities) are strings; convert with `toNumber` only for display/charts.
- `apps/web` is organised by feature: `src/features/{dashboard,trades,accounts,sync}`, shared UI in `src/shared` (shadcn-style
  primitives in `shared/ui`, hand-written because the shadcn CLI needs network access).
- Filters (account, from, to) live in the URL via `shared/hooks/useStatsFilter`.
- `apps/mobile` (Expo) is not created yet.
- Dev: `pnpm install && pnpm dev` (Vite on :5173, proxies `/api` to `localhost:8080`; override with `VITE_API_PROXY`).

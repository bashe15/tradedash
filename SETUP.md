# Project Setup & Running Guide (`TradeDash`)

This guide walks through repository initialization, broker credential configuration, and running the multi-container stack (`postgres`, `backend`, `frontend`) as well as local hot-reload development.

---

## 1. Prerequisites

Ensure the following tools are installed on your machine:
* **Docker & Docker Compose** (`v2.20+`)
* **Java 21 (JDK)** *(only required if running backend tests/builds outside Docker)*
* **Node.js 22+ & `pnpm` (`v9+`)** *(only required if running frontend dev server outside Docker)*

---

## 2. Repository Structure

Create the project root with the following directory structure:

```text
tradedash/
├── ARCHITECTURE.md             # System architecture & schema design
├── SETUP.md                    # This setup & operations guide
├── docker-compose.yml          # Orchestrates postgres, backend, and frontend containers
├── .env.example                # Template for environment variables & broker secrets
├── backend/
│   ├── CLAUDE.md               # AI agent guidelines for Backend
│   ├── Dockerfile              # Multi-stage Gradle -> JRE 21 Alpine container build
│   └── ...
└── frontend/
    ├── CLAUDE.md               # AI agent guidelines for Frontend
    ├── Dockerfile              # Multi-stage Node 22 -> Nginx Alpine container build
    ├── nginx.conf              # SPA routing + /api reverse proxy
    └── ...
```

---

## 3. Broker API Credentials Setup

### A. Interactive Brokers (IBKR Flex Web Service)
1. Log in to **IBKR Client Portal** $\rightarrow$ **Performance & Reports** $\rightarrow$ **Flex Queries**.
2. Create a new **Activity Flex Query** (XML format) including:
   * *Trades* (Executions / Trade Confirmations)
   * *Cash Transactions* (Dividends, Withholding Tax, Deposits/Withdrawals)
   * *Open Positions* (level of detail: Summary; gives the mark prices for the Holdings page: current price, market value, unrealized P/L)
   * *Account Information* (lets TradeDash detect your IBKR base currency and reuse IBKR's FX rates)
   * Trades **level of detail: Execution** (Order / Closed Lot rows are ignored)
   * Delivery configuration: **Date format `yyyyMMdd`**, **Time format `HHmmss`**, separator `;` (ISO `yyyy-MM-dd` / `HH:mm:ss` also work)
   * Period: as long as possible (up to 365 days). FIFO P&L needs the **full trade history** — positions opened before the earliest
     statement date cannot be matched. Older history can be backfilled by syncing with an explicit date range (fetched in 365-day windows).
3. Note the **Query ID** (e.g., `123456`). The query must cover exactly **one** IBKR account; a sync stops with an error if it returns several.
4. Go to **Reports** $\rightarrow$ **Settings** $\rightarrow$ **Flex Web Service Configuration**, enable it, and generate your **Flex Token**. Note its **expiry date**: you save it with the token as `expiresOn`.

### B. Trading 212 (Public API)
1. Open **Trading 212** $\rightarrow$ **Settings** $\rightarrow$ **API (Beta)**.
2. Generate a new API key pair with read permissions for **History (Orders, Dividends, Transactions)** and **Account Data**.
3. Copy both the **API Key** and **API Secret** (the secret is shown only once).
4. In TradeDash open **Accounts**, register a **Trading 212** account, and paste the key and secret in its credentials panel. They don't expire, so there is no expiry date. They are stored AES-256-GCM encrypted in the database; never put them in `.env`.
5. Press **Sync**. Trading 212 rate-limits its history endpoints (about one page of 50 records every 10 s per endpoint), so a first full-history sync of a large account can take several minutes; later scheduled syncs only re-fetch the lookback window.
6. A practice (demo) key needs `TRADING212_BASE_URL=https://demo.trading212.com`; a key used against the wrong environment is rejected with 401. The setting is app-wide, not per account.

If a sync fails, the account's sync history shows why: 401 means the key/secret or environment is wrong, 403 names the API permission to enable on the key.

---

## 4. Environment Configuration

Copy `.env.example` to `.env` in the repository root and fill in your credentials:

```bash
cp .env.example .env
```

```env
# --- Database (PostgreSQL Container) ---
POSTGRES_DB=tradedash
POSTGRES_USER=tradedash_user
POSTGRES_PASSWORD=change_me_strong_password

# --- Backend Service ---
BASE_REPORTING_CURRENCY=EUR

# --- Broker credentials (token, query ID) are stored in the DB, encrypted with this key ---
CREDENTIALS_ENCRYPTION_KEY=   # openssl rand -base64 32

# --- Trading 212 (API key and secret are stored per account in the DB, not here) ---
TRADING212_BASE_URL=https://live.trading212.com   # or https://demo.trading212.com for a practice account
```

*(Note: Never commit `.env` to Git. Ensure `.env` is listed in root `.gitignore`, `backend/.dockerignore`, and `frontend/.dockerignore`.)*

---

## 5. Running the Full Multi-Container Stack (Recommended)

To build and launch all three separate containers (**PostgreSQL**, **Backend**, and **Frontend**):

```bash
# Build images and start all containers in detached mode
docker compose up --build -d

# Verify all 3 containers are running and healthy
docker compose ps
```

Once healthy:
* **Web Dashboard**: Open [http://localhost:3000](http://localhost:3000)
* **Backend OpenAPI / Swagger UI** (via Nginx proxy): [http://localhost:8080/swagger-ui](http://localhost:8080/swagger-ui) (health check: [http://localhost:8080/health](http://localhost:8080/health))

### Useful Container Commands
```bash
# Stream logs for a specific container
docker compose logs -f backend
docker compose logs -f frontend

# Rebuild only one container after code changes
docker compose up --build -d backend

# Stop containers (preserves PostgreSQL volume data)
docker compose down
```

### API reference

The full API is described in [`backend/openapi.yaml`](backend/openapi.yaml) (OpenAPI 3). Import it into Postman or Insomnia, or open it in https://editor.swagger.io. For Postman, import [`postman/TradeDash.postman_collection.json`](postman/TradeDash.postman_collection.json): it has every request in run order, and it stores the user and account ids for you. Put your IBKR token in the collection variables' *Current value* only. The running backend also serves its generated spec at `/v3/api-docs` and Swagger UI at `/swagger-ui.html`.

### Users

People who use TradeDash. Passwords are stored only as BCrypt hashes and are never returned. Usernames are case-insensitive (stored lowercase: 3-50 of `a-z 0-9 . _ -`); passwords need 8-72 characters. There is no login yet, so these endpoints are open.

| Method | Path | Body | Result |
|---|---|---|---|
| `POST` | `/api/users` | `{"username","password","firstName","lastName"}` | 201 user, 409 if the username is taken |
| `GET` | `/api/users` | | all users |
| `GET` | `/api/users/{id}` | | one user, 404 if unknown |
| `PUT` | `/api/users/{id}` | `{"username","firstName","lastName"}` | updated user |
| `PUT` | `/api/users/{id}/password` | `{"currentPassword","newPassword"}` | 204, 403 if the current password is wrong |
| `DELETE` | `/api/users/{id}` | | 204 |

### Importing broker data (sync)

Broker credentials live in the database, not in `.env`. The token is encrypted with `CREDENTIALS_ENCRYPTION_KEY` (AES-256-GCM) and is never returned by the API. Generate the key once with `openssl rand -base64 32`, put it in `.env`, and back it up: if it's lost or changed, the saved tokens have to be entered again.

1. Register the broker account once (`baseCurrency` is the currency your stats are reported in):
   ```bash
   curl -X POST localhost:8080/api/accounts -H 'Content-Type: application/json' \
     -d '{"brokerType":"IBKR","alias":"IBKR main","baseCurrency":"EUR"}'
   ```
2. Save its credentials. The fields per broker are listed by `GET /api/brokers`: secret fields go in `secrets`, the others in `settings`. For IBKR, `expiresOn` is the last day the token works, as shown by IBKR when you generate it. Calling it again replaces the stored credentials.
   ```bash
   curl -X PUT localhost:8080/api/accounts/<account-id>/credentials -H 'Content-Type: application/json' \
     -d '{"secrets":{"token":"<flex-token>"},"settings":{"queryId":"<flex-query-id>"},"expiresOn":"2026-12-15"}'
   ```
   `GET` on the same URL shows a masked token, the expiry date, `daysUntilExpiry`, `expiresSoon` (14 days or less) and `expired`. `DELETE` removes them. An account with missing or expired credentials isn't synced.
3. **Scheduled sync** (on by default): every day at 06:00 UTC, all accounts with valid credentials are synced over the last 7 days. Already-stored records are skipped. Settings: `SYNC_SCHEDULE_ENABLED`, `SYNC_SCHEDULE_CRON` (Spring cron, e.g. `0 0 6 * * *`), `SYNC_SCHEDULE_ZONE`, `SYNC_LOOKBACK_DAYS`.
4. **Manual sync / backfill**: the request waits until the sync finishes. Dates are inclusive, UTC. Ranges over 365 days are split automatically for IBKR. Leave the body out to use the Flex query's own period.
   ```bash
   # all accounts (the same command the scheduler runs)
   curl -X POST localhost:8080/api/sync -H 'Content-Type: application/json' -d '{"from":"2023-01-01","to":"2025-12-14"}'
   # one account
   curl -X POST localhost:8080/api/accounts/<account-id>/sync -H 'Content-Type: application/json' -d '{"from":"2023-01-01","to":"2025-12-14"}'
   ```
   `/api/sync` returns one run per synced account and lists skipped accounts with a reason (`NO_CREDENTIALS`, `TOKEN_EXPIRED`, `ALREADY_RUNNING`, ...).
5. Check the history: `curl localhost:8080/api/accounts/<account-id>/sync-runs`. A broker error gives status `FAILED` with an `errorMessage`.

---

## 6. Local Development Workflow (Hot-Reload)

If you want fast iteration with hot-reload while keeping PostgreSQL in Docker:

1. **Start only the PostgreSQL container**:
   ```bash
   docker compose up -d postgres
   ```
2. **Run the Backend locally** (stop the backend container first: `docker compose stop backend`, so port 8080 is free and its scheduler doesn't run too):
   ```bash
   cd backend
   ./gradlew run      # reads ../.env itself and connects to the Docker postgres on localhost
   ```
   **Debugging the sync scheduler in IntelliJ:** pick the shared run configuration **Backend (debug scheduler)** (from `.run/`) and press Debug. It fires every 5 minutes instead of 06:00 UTC and logs each cycle and every IBKR request at DEBUG. The `broker-sync-scheduler` coroutine appears in the Debug window's **Coroutines** tab; good breakpoints are the `delay(...)` in `BrokerSyncScheduler.runForever()`, `runOnce()` and `SyncAllAccountsService.syncAll()`. Each scheduled run makes real IBKR requests (imports are idempotent). Without IntelliJ: `SYNC_SCHEDULE_CRON="0 */5 * * * *" LOG_LEVEL_SCHEDULER=DEBUG ./gradlew run`.
3. **Generate OpenAPI TypeScript Client & Run Frontend Dev Server**:
   ```bash
   cd frontend
   pnpm install
   pnpm --filter @tradedash/core gen:api        # Generates types from backend/openapi.yaml
   pnpm --filter web dev                        # Starts Vite dev server on http://localhost:5173
   ```

---

## 7. Initializing the Project with Claude Code

To have Claude Code scaffold and implement the project step-by-step using your guidelines:

1. Place `ARCHITECTURE.md`, `SETUP.md`, `backend/CLAUDE.md`, and `frontend/CLAUDE.md` into your project folder.
2. Open your terminal in the root directory and start Claude Code:
   ```bash
   claude
   ```
3. Give Claude this kickoff instruction:
   > *"Read `ARCHITECTURE.md`, `SETUP.md`, `backend/CLAUDE.md`, and `frontend/CLAUDE.md`. Start by scaffolding the root `docker-compose.yml` and `.env.example`, then implement the `backend/` service with its multi-stage `Dockerfile`, followed by the `frontend/` monorepo with its multi-stage `Dockerfile`. Verify each container builds cleanly with `docker build`."*
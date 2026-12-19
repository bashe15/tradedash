# TradeDash

Personal trading analytics: imports broker activity (IBKR Flex and Trading 212) into PostgreSQL, matches trades FIFO, serves stats over a REST API, and shows them in a React dashboard.

- `backend/`: Kotlin 2.3, JVM 21, **Ktor 3 + Koin + Exposed (R2DBC) + Flyway**. Read `backend/Claude.md` for architecture rules.
- `frontend/`: React + Vite SPA in a pnpm/Turborepo workspace (`packages/core` shared API client and hooks, `apps/web` UI). Read `frontend/CLAUDE.md`.
- `docker-compose.yml`: `postgres` + `backend` (port 8080) + `frontend` (nginx on port 3000, proxies `/api` to the backend). Settings come from the root `.env` (template: `.env.example`).
- API contract: `backend/openapi.yaml` (served at `/swagger-ui`) and `postman/TradeDash.postman_collection.json`.

## Layout (hexagonal, dependencies point inward)

`infrastructure` → `application` → `domain`, all under `backend/src/main/kotlin/com/tradedash/`.

- `domain/`: pure Kotlin. No Ktor, Koin, Exposed or `@Serializable`. Money is `BigDecimal`, never `Double`.
- `application/port/{inbound,outbound}` interfaces, `application/usecase/` implementations, `application/ApplicationExceptions.kt`.
- `infrastructure/adapter/inbound/rest/` DTOs, `Problems.kt` (exception → RFC 9457 status), `RequestSupport.kt`; route files in `rest/routes/`.
- `infrastructure/adapter/outbound/persistence/` `Tables.kt` + `Exposed*Repository`; `ibkr/` Flex client.
- `infrastructure/config/Modules.kt` is the only Koin wiring; `ApplicationSetup.kt` installs plugins and registers routes.
- Schema: `backend/src/main/resources/db/migration/V<n>__*.sql` (Flyway owns the schema; Exposed never creates tables).

## Frontend layout (`frontend/`, pnpm workspace + Turborepo, TypeScript strict)

- `packages/core` (`@tradedash/core`, platform-agnostic, will be shared with React Native): `api/schema.d.ts` generated from `backend/openapi.yaml` by `pnpm gen:api`, `api/client.ts` (openapi-fetch + `unwrap` → `ApiError`), `api/types.ts` aliases, TanStack Query hooks in `hooks/` with keys in `hooks/keys.ts`, chart transformers, formatters. No `react-dom`, `window`, `document` or JSX here.
- `apps/web`: React 19 + Vite + Tailwind, react-router routes in `src/app/App.tsx` (Dashboard, Holdings, Trades, Accounts, lazy-loaded), code by feature in `src/features/{dashboard,holdings,trades,accounts,sync}`, shared UI in `src/shared`. Charts: lightweight-charts (time series), Recharts (bars).
- `frontend/nginx.conf` serves the build and proxies `/api/` to `backend:8080`; Vite dev proxies `/api` to `localhost:8080` (`VITE_API_PROXY` to override).

## Commands

```bash
docker compose up --build -d && curl -s localhost:8080/health   # {"status":"UP","database":"UP"}
docker compose logs -f backend
# Tests (from backend/, no local JDK needed; Testcontainers needs Docker):
docker run --rm -e JAVA_TOOL_OPTIONS=-XX:UseSVE=0 -v "$PWD":/workspace -v tradedash-gradle-cache:/home/gradle/.gradle \
  -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -e TESTCONTAINERS_RYUK_DISABLED=true -w /workspace gradle:8.12-jdk21-alpine gradle test --no-daemon
docker build -t tradedash-backend backend/
# Frontend (from frontend/; corepack enable once):
pnpm install && pnpm dev                # Vite on :5173
pnpm gen:api && pnpm typecheck && pnpm build
docker build -t tradedash-frontend frontend/
```

Full stack: `bash ./startup.sh --build`, dashboard on http://localhost:3000. CI (`.github/workflows/ci.yml`) runs backend tests, the frontend type-drift check, typecheck, build and a compose smoke test on every PR; CD (`cd.yml`) publishes both images to ghcr.io on `main` and `v*.*.*` tags.

Local JDK alternative: `cd backend && ./gradlew test` / `./gradlew run` (not `bootRun`, there is no Spring any more; it loads the root `.env` and targets the Docker postgres on localhost). IntelliJ: `.run/Backend (debug scheduler)` for debugging the sync scheduler coroutine.

## Rules

- Never read, print or commit `.env`, `CREDENTIALS_ENCRYPTION_KEY`, IBKR Flex tokens or Trading 212 keys. Broker tokens live encrypted in the database (`PUT /api/accounts/{id}/credentials`), not in env vars.
- Any REST change updates `backend/openapi.yaml`, the Postman collection **and** the regenerated `frontend/packages/core/src/api/schema.d.ts` (`pnpm gen:api`) in the same commit. Never hand-write backend types in the frontend.
- Never put secrets in `VITE_*` variables or frontend code: they end up in the public bundle.
- Never edit an applied migration; add a new `V<n+1>__*.sql`.
- Commit messages, pull requests and GitHub comments carry no Claude attribution: no "Generated with Claude Code" line, no `Co-Authored-By: Claude` trailer, no `Claude-Session:` link, no robot emoji. Enforced by `.claude/settings.json` (`attribution` empty) and the `.githooks/commit-msg` hook; enable it once per clone with `git config core.hooksPath .githooks`.
- Imports must be idempotent: `(broker, external_execution_id)` / `(broker, external_tx_id)` are unique.

## Subagents (`.claude/agents/`)

- `backend-dev`: works only in `backend/` and `postman/`.
- `frontend-dev`: works only in `frontend/`.

For a feature that touches both sides (e.g. adding Trading 212), the lead session first writes and commits the contract in `backend/openapi.yaml`, then runs both agents in parallel against it. Neither agent changes the contract; a needed change goes back to the lead. The lead then runs the full stack (`run-locally`), `security-review`, and opens one PR.

## Skills

`.claude/skills/`: `run-locally`, `add-endpoint`, `database-change`, `ibkr-sync`, `add-broker`, `release`, `security-review`.

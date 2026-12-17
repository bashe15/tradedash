# TradeDash

Personal trading analytics: imports broker activity (IBKR Flex today, Trading 212 planned) into PostgreSQL, matches trades FIFO, and serves stats over a REST API.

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

## Commands

```bash
docker compose up --build -d && curl -s localhost:8080/health   # {"status":"UP","database":"UP"}
docker compose logs -f backend
# Tests (from backend/, no local JDK needed; Testcontainers needs Docker):
docker run --rm -e JAVA_TOOL_OPTIONS=-XX:UseSVE=0 -v "$PWD":/workspace -v tradedash-gradle-cache:/home/gradle/.gradle \
  -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -e TESTCONTAINERS_RYUK_DISABLED=true -w /workspace gradle:8.12-jdk21-alpine gradle test --no-daemon
docker build -t tradedash-backend backend/
```

Local JDK alternative: `cd backend && ./gradlew test` / `./gradlew run` (not `bootRun`, there is no Spring any more; it loads the root `.env` and targets the Docker postgres on localhost). IntelliJ: `.run/Backend (debug scheduler)` for debugging the sync scheduler coroutine.

## Rules

- Never read, print or commit `.env`, `CREDENTIALS_ENCRYPTION_KEY`, IBKR Flex tokens or Trading 212 keys. Broker tokens live encrypted in the database (`PUT /api/accounts/{id}/credentials`), not in env vars.
- Any REST change updates `backend/openapi.yaml` **and** the Postman collection in the same commit.
- Never edit an applied migration; add a new `V<n+1>__*.sql`.
- Imports must be idempotent: `(broker, external_execution_id)` / `(broker, external_tx_id)` are unique.

## Skills

`.claude/skills/`: `run-locally`, `add-endpoint`, `database-change`, `ibkr-sync`, `add-broker`, `release`, `security-review`.

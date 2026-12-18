---
name: run-locally
description: Start, stop, rebuild or debug the TradeDash stack on a developer machine (startup.sh / docker compose with postgres, backend and the nginx frontend, health checks, logs, backend via ./gradlew run and frontend via the Vite dev server). Use when asked to run the app or the dashboard, check it's up, or read backend or frontend logs.
---

# Run TradeDash locally

The stack is three containers from the root `docker-compose.yml`:

| Container | What | Host port |
|---|---|---|
| `tradedash-postgres` | Postgres 16 | `127.0.0.1:5432` |
| `tradedash-backend` | Ktor API | `8080` (Swagger, Postman, direct API calls) |
| `tradedash-frontend` | nginx serving the React build, proxying `/api` to `backend:8080` | `${FRONTEND_PORT:-3000}` |

The browser only talks to the frontend; `/api` goes through nginx on the same origin, so no CORS is involved in Docker.

## 1. Environment

```bash
test -f .env || cp .env.example .env
```

Then make sure `.env` has a non-placeholder `POSTGRES_PASSWORD` and a `CREDENTIALS_ENCRYPTION_KEY`. If the key is empty, ask the developer to run `openssl rand -base64 32` and paste the result themselves. Do not print `.env`, and do not generate or change the key for them: a new key makes every stored broker token unreadable (`CREDENTIALS_UNREADABLE`).

Check the key is set without showing it: `grep -c '^CREDENTIALS_ENCRYPTION_KEY=.\+' .env` (should print 1).

## 2. Start and check health

```bash
bash ./startup.sh --build             # checks Docker and .env, builds, starts, waits for /health and the frontend
# or plain compose:
docker compose up --build -d          # rebuild one part: docker compose up --build -d backend   (or frontend)
docker compose ps                     # all three healthy
curl -s localhost:8080/health         # {"status":"UP","database":"UP"}; 503 + DOWN if Postgres isn't reachable
curl -s localhost:3000/healthz        # ok (nginx itself, doesn't touch the backend)
curl -s -o /dev/null -w '%{http_code}\n' localhost:3000/api/accounts   # 200: nginx reaches the backend; 502/504: it can't
```

`startup.sh` isn't executable in git, so run it with `bash`. Other flags: `--logs`, `--recreate`, `--down`.

Startup order is enforced by healthchecks: backend waits for Postgres, frontend waits for the backend (backend HEALTHCHECK greps `/health` for `"status":"UP"`, start period 40 s). Open http://localhost:3000 for the dashboard, http://localhost:8080/swagger-ui for the API.

## 3. Logs

```bash
docker compose logs -f backend
docker compose logs --since 10m backend | grep -E 'ERROR|WARN|IBKR|sync'
docker compose logs -f frontend      # nginx access/error log: look for 502/504 on /api/
```

`CallLogging` only logs `/api/*` calls. Startup runs Flyway first, so migration errors appear before Ktor starts. Frontend errors that happen in the browser (failed queries, render errors) are in the browser devtools console, not in the container log; API failures surface there as `ApiError` with the problem's `detail`.

## Common startup failures

| Log / symptom | Cause | Fix |
|---|---|---|
| `Set CREDENTIALS_ENCRYPTION_KEY in .env` from compose | key empty | developer adds it (step 1) |
| `CREDENTIALS_ENCRYPTION_KEY must decode to 32 bytes` | key not `openssl rand -base64 32` output | regenerate; saved tokens must be re-entered |
| Flyway `Validate failed` / checksum mismatch | an applied migration was edited | revert the edit, add a new `V<n>` instead |
| `password authentication failed` | `.env` password changed after the `pgdata` volume was created | restore the old password, or `docker compose down -v` (deletes all data, ask first) |
| JVM `SIGILL` on Apple M4 | SVE bug in JDK 21 | already handled by `-XX:UseSVE=0` in the Dockerfile; add `JAVA_TOOL_OPTIONS=-XX:UseSVE=0` when running outside Docker |
| Port 5432/8080/3000 in use | another app | stop it, or change the host port in compose / `FRONTEND_PORT` in `.env` |
| `/api/...` returns 502 from port 3000 | backend down or restarting | `docker compose ps`, then backend logs; nginx re-resolves `backend` every 30 s, so it recovers on its own |
| A sync from the UI fails after ~5 min with 504 | nginx `proxy_read_timeout 300s` | sync a shorter date range, or use `POST localhost:8080/api/sync` directly |
| Frontend image build fails at `pnpm install --frozen-lockfile` | `package.json` changed without updating `pnpm-lock.yaml` | run `pnpm install` in `frontend/` and commit the lockfile |
| Dashboard loads but data is stale after a code change | old image | `docker compose up --build -d frontend` |

## Backend outside Docker (faster iteration)

```bash
docker compose up -d postgres
cd backend
./gradlew run                        # not bootRun. The run task loads ../.env itself and points at localhost:5432
```

Stop the backend container first (`docker compose stop backend`): it holds port 8080 and runs its own scheduler. `-Dkotlinx.coroutines.debug` is set by the run task, so log thread names show the coroutine (`@broker-sync-scheduler#2`). `LOG_LEVEL_SCHEDULER=DEBUG` / `LOG_LEVEL_IBKR=DEBUG` log each scheduler cycle and every Flex request. IntelliJ: shared run configuration `.run/Backend (debug scheduler).run.xml` (Gradle `run`, cron every 5 minutes, both at DEBUG).

`application.yaml` defaults point at `localhost:5432/tradedash`. Set `SYNC_SCHEDULE_ENABLED=false` if you don't want the 06:00 UTC scheduled sync to fire.

## Frontend outside Docker (hot reload)

```bash
cd frontend
corepack enable                      # once: provides the pnpm version pinned in package.json
pnpm install
pnpm dev                             # Vite on http://localhost:5173, proxies /api to http://localhost:8080
```

Point it at another backend with `VITE_API_PROXY=http://localhost:9090 pnpm dev`. The backend can be the Docker one or `./gradlew run`. Calling the backend from another origin directly needs it in `CORS_ALLOWED_ORIGINS` (default already allows `http://localhost:3000,http://localhost:5173`).

After changing `backend/openapi.yaml`, run `pnpm gen:api` so `packages/core/src/api/schema.d.ts` and the TypeScript types match. Checks before committing: `pnpm typecheck && pnpm build`.

## Stop

`docker compose down` keeps the database. `docker compose down -v` deletes the `pgdata` volume and every imported trade: only with the developer's explicit OK.

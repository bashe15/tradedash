---
name: run-locally
description: Start, stop, rebuild or debug the TradeDash stack on a developer machine (docker compose, /health, logs, running the backend outside Docker). Use when asked to run the app, check it's up, or read backend logs.
---

# Run TradeDash locally

The stack is two containers from the root `docker-compose.yml`: `tradedash-postgres` (Postgres 16, `127.0.0.1:5432`) and `tradedash-backend` (Ktor, `localhost:8080`). There is no frontend container yet, so **don't use `./startup.sh`**: it refuses to start without `frontend/Dockerfile`.

## 1. Environment

```bash
test -f .env || cp .env.example .env
```

Then make sure `.env` has a non-placeholder `POSTGRES_PASSWORD` and a `CREDENTIALS_ENCRYPTION_KEY`. If the key is empty, ask the developer to run `openssl rand -base64 32` and paste the result themselves. Do not print `.env`, and do not generate or change the key for them: a new key makes every stored broker token unreadable (`CREDENTIALS_UNREADABLE`).

Check the key is set without showing it: `grep -c '^CREDENTIALS_ENCRYPTION_KEY=.\+' .env` (should print 1).

## 2. Start and check health

```bash
docker compose up --build -d          # or: docker compose up --build -d backend   (rebuild just the backend)
docker compose ps                     # both services should be healthy
curl -s localhost:8080/health         # {"status":"UP","database":"UP"}; 503 + DOWN if Postgres isn't reachable
```

The backend container's own HEALTHCHECK greps `/health` for `"status":"UP"` (start period 40 s). Swagger UI: http://localhost:8080/swagger-ui.

## 3. Logs

```bash
docker compose logs -f backend
docker compose logs --since 10m backend | grep -E 'ERROR|WARN|IBKR|sync'
```

`CallLogging` only logs `/api/*` calls. Startup runs Flyway first, so migration errors appear before Ktor starts.

## Common startup failures

| Log / symptom | Cause | Fix |
|---|---|---|
| `Set CREDENTIALS_ENCRYPTION_KEY in .env` from compose | key empty | developer adds it (step 1) |
| `CREDENTIALS_ENCRYPTION_KEY must decode to 32 bytes` | key not `openssl rand -base64 32` output | regenerate; saved tokens must be re-entered |
| Flyway `Validate failed` / checksum mismatch | an applied migration was edited | revert the edit, add a new `V<n>` instead |
| `password authentication failed` | `.env` password changed after the `pgdata` volume was created | restore the old password, or `docker compose down -v` (deletes all data, ask first) |
| JVM `SIGILL` on Apple M4 | SVE bug in JDK 21 | already handled by `-XX:UseSVE=0` in the Dockerfile; add `JAVA_TOOL_OPTIONS=-XX:UseSVE=0` when running outside Docker |
| Port 5432/8080 in use | another Postgres or app | stop it, or change the host port in compose |

## Backend outside Docker (faster iteration)

```bash
docker compose up -d postgres
cd backend
./gradlew run                        # not bootRun. The run task loads ../.env itself and points at localhost:5432
```

Stop the backend container first (`docker compose stop backend`): it holds port 8080 and runs its own scheduler. `-Dkotlinx.coroutines.debug` is set by the run task, so log thread names show the coroutine (`@broker-sync-scheduler#2`). `LOG_LEVEL_SCHEDULER=DEBUG` / `LOG_LEVEL_IBKR=DEBUG` log each scheduler cycle and every Flex request. IntelliJ: shared run configuration `.run/Backend (debug scheduler).run.xml` (Gradle `run`, cron every 5 minutes, both at DEBUG).

`application.yaml` defaults point at `localhost:5432/tradedash`. Set `SYNC_SCHEDULE_ENABLED=false` if you don't want the 06:00 UTC scheduled sync to fire.

## Stop

`docker compose down` keeps the database. `docker compose down -v` deletes the `pgdata` volume and every imported trade: only with the developer's explicit OK.

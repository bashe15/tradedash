# TradeDash

Personal trading analytics. TradeDash imports broker activity (IBKR Flex today, Trading 212 planned) into PostgreSQL, matches trades FIFO, and shows the stats in a web dashboard.

| Part | Stack | Port |
|---|---|---|
| `backend/` | Kotlin 2.3, JVM 21, Ktor 3, Koin, Exposed, Flyway | 8080 |
| `frontend/` | React + TypeScript + Vite (pnpm / Turborepo workspace), served by nginx in Docker | 3000 (Docker), 5173 (dev) |
| `postgres` | PostgreSQL 16 in Docker | 5432 (localhost only) |

More detail: [SETUP.md](SETUP.md) (broker credentials, API walkthrough) and [Architecture.md](Architecture.md).

## Backend architecture

The backend is hexagonal: dependencies point inward, and adapters plug into ports. Routes and the sync scheduler call use-case interfaces; the domain imports no framework; Koin in `config/Modules.kt` is the only place that binds each adapter to its port.

![Backend architecture: adapters call and implement ports, the domain imports nothing](docs/backend-architecture.svg)

## Prerequisites

- **Docker** with Docker Compose v2 (needed in every setup, Postgres always runs in Docker)
- For local development only:
  - **JDK 21** for the backend (Gradle wrapper is included, no Gradle install needed)
  - **Node.js 22+** and **pnpm** for the frontend (`corepack enable` picks up the pinned pnpm version)

## 1. Configure `.env`

All settings come from a `.env` file in the repository root. Create it from the template:

```bash
cp .env.example .env
```

Then edit `.env` and set at least:

| Variable | What to put there |
|---|---|
| `POSTGRES_PASSWORD` | Any strong password. Don't change it later: the database volume keeps the first one. |
| `CREDENTIALS_ENCRYPTION_KEY` | Output of `openssl rand -base64 32`. Required, the backend won't start without it. |

`CREDENTIALS_ENCRYPTION_KEY` encrypts the broker tokens stored in the database. **Back it up.** If it is lost or changed, every saved broker token has to be entered again.

Broker credentials (IBKR token and Flex Query ID) are not put in `.env`. They are saved per account through the API, see [SETUP.md](SETUP.md#importing-broker-data-sync).

Never commit `.env`; it is already in `.gitignore`.

## 2. Run the full stack with Docker (recommended)

This starts Postgres, the backend and the frontend as three containers.

```bash
bash ./startup.sh --build     # build images and start everything
```

The script checks Docker, creates `.env` from the template if it is missing, starts the containers and waits until they answer. When it finishes:

- Dashboard: http://localhost:3000
- Backend health: http://localhost:8080/health (should return `{"status":"UP","database":"UP"}`)
- Swagger UI: http://localhost:8080/swagger-ui

Other options:

```bash
bash ./startup.sh             # start again, reuses existing images
bash ./startup.sh --logs      # start and follow the logs
bash ./startup.sh --recreate  # force recreate the containers
bash ./startup.sh --down      # stop and remove the containers (database data is kept)
```

`startup.sh` is not marked executable in git, so run it with `bash` (or `chmod +x startup.sh` once and use `./startup.sh`).

Without the script, plain Compose works too:

```bash
docker compose up --build -d
docker compose ps
docker compose logs -f backend
docker compose down           # keeps the database volume
```

`docker compose down -v` also deletes the `pgdata` volume, which means **all imported trades are lost**.

## 3. Local development (hot reload)

Run Postgres in Docker, and the backend and frontend directly on your machine.

### Database

```bash
docker compose up -d postgres
```

If the full stack is already running, stop the backend container so port 8080 is free and its scheduled sync doesn't run twice:

```bash
docker compose stop backend frontend
```

### Backend (port 8080)

```bash
cd backend
./gradlew run
```

Use `run`, not `bootRun` (this is Ktor, not Spring). The `run` task reads the root `.env` itself and connects to the Docker Postgres on `localhost:5432`. Flyway applies the migrations at startup.

Check it: `curl -s localhost:8080/health`

Useful extras:

- `SYNC_SCHEDULE_ENABLED=false ./gradlew run` to skip the scheduled 06:00 UTC broker sync.
- `LOG_LEVEL_SCHEDULER=DEBUG LOG_LEVEL_IBKR=DEBUG ./gradlew run` for detailed sync logs.
- IntelliJ: the shared run configuration **Backend (debug scheduler)** in `.run/`.
- Tests: `./gradlew test` (Testcontainers, so Docker must be running).

### Frontend (port 5173)

In a second terminal:

```bash
cd frontend
corepack enable          # once, provides the pnpm version pinned in package.json
pnpm install
pnpm dev                 # Vite dev server on http://localhost:5173
```

The Vite dev server proxies `/api` to `http://localhost:8080`, so the browser talks to the backend through the dev server. To point it at another backend, set `VITE_API_PROXY`, for example `VITE_API_PROXY=http://localhost:9090 pnpm dev`.

If you call the backend directly from another origin, add that origin to `CORS_ALLOWED_ORIGINS` in `.env` (comma separated). The default already allows `http://localhost:3000` and `http://localhost:5173`.

Other frontend commands:

```bash
pnpm gen:api       # regenerate TypeScript API types from backend/openapi.yaml
pnpm typecheck
pnpm build
```

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `Set CREDENTIALS_ENCRYPTION_KEY in .env` | Key is empty | Add `openssl rand -base64 32` output to `.env` |
| `CREDENTIALS_ENCRYPTION_KEY must decode to 32 bytes` | Key isn't 32 bytes of base64 | Generate it again with the command above (saved tokens must be re-entered) |
| `password authentication failed` | `POSTGRES_PASSWORD` changed after the volume was created | Restore the old password, or `docker compose down -v` (deletes all data) |
| `Permission denied: ./startup.sh` | Script isn't executable | Use `bash ./startup.sh` |
| JVM crash (`SIGILL`) on Apple M4 outside Docker | JDK 21 SVE bug | `./gradlew run` already sets `-XX:UseSVE=0`; for other commands set `JAVA_TOOL_OPTIONS=-XX:UseSVE=0` |
| Port 5432, 8080 or 3000 in use | Another app uses it | Stop it, or change the host port in `docker-compose.yml` / `FRONTEND_PORT` in `.env` |

## API

- OpenAPI spec: [`backend/openapi.yaml`](backend/openapi.yaml), served at http://localhost:8080/swagger-ui
- Postman collection: [`postman/TradeDash.postman_collection.json`](postman/TradeDash.postman_collection.json)

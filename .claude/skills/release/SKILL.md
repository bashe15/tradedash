---
name: release
description: Cut a TradeDash release of backend and frontend (backend tests, frontend API-type check, typecheck and build, both Docker images, full-stack smoke test, merge to main, version bump, git tag that triggers CD). Use when asked to release, ship, tag a version, or merge a finished branch into main.
---

# Release

Merging to `main`, pushing a tag and pushing `main` are visible to everyone and hard to undo: **confirm with the developer before each of those steps**. Everything before them can run freely.

A release ships two images, `tradedash-backend` and `tradedash-frontend`, from one git tag. CI and CD do most of the work:

- `.github/workflows/ci.yml` runs on every PR: backend `./gradlew test buildFatJar`, frontend `pnpm gen:api` drift check + `pnpm typecheck` + `pnpm build`, and a `docker compose up --wait` smoke test of all three containers.
- `.github/workflows/cd.yml` runs on push to `main` and on tags `v*.*.*`: it re-runs CI, then builds both images for `linux/amd64` and `linux/arm64` and pushes them to `ghcr.io/<owner>/tradedash-backend` and `ghcr.io/<owner>/tradedash-frontend` (main → `:main`, `:latest`, `:sha-…`; tag `v1.2.3` → `:1.2.3`, `:1.2`, `:sha-…`).

Versioning: git tags `vMAJOR.MINOR.PATCH` (none exist yet; the first is `v0.1.0` unless told otherwise). Keep `version` in `backend/build.gradle.kts` (currently `0.0.1-SNAPSHOT`) and `version` in `frontend/apps/web/package.json` (currently `0.1.0`) in step with the tag. Ask which bump if it isn't stated.

## 1. Clean branch

```bash
git status --short             # only intended changes; never `git add -A` (.env must stay untracked)
git fetch origin && git log --oneline origin/main..HEAD
```

## 2. Backend tests (green, nothing skipped or disabled to get there)

```bash
cd backend && ./gradlew test buildFatJar     # same as CI; Testcontainers needs Docker running
```

No local JDK: use the `docker run … gradle test` command in `CLAUDE.md`.

## 3. Frontend checks (same as CI)

```bash
cd frontend
corepack enable && pnpm install --frozen-lockfile
pnpm gen:api && git diff --exit-code -- packages/core/src/api/schema.d.ts   # fails if openapi.yaml changed but types weren't regenerated
pnpm typecheck
pnpm build                                   # Vite bundle in apps/web/dist
```

If `schema.d.ts` differs, commit the regenerated file: the frontend Docker build context is `frontend/` only and can't read `backend/openapi.yaml`.

## 4. Docker images and full-stack smoke test

```bash
docker compose up --build --detach --wait --wait-timeout 180   # builds both images, waits for every healthcheck
curl -fsS localhost:8080/health            # {"status":"UP","database":"UP"}
curl -fsS localhost:3000/healthz           # nginx up
curl -s -o /dev/null -w '%{http_code}\n' localhost:3000/api/accounts   # not 502/504: nginx reaches the backend
docker compose logs backend | grep -iE 'flyway|error'
```

Then open http://localhost:3000 and click through Dashboard, Trades and Accounts (no console errors, data loads). Optionally run the Postman folders `0.`-`4.`; a real IBKR sync needs the developer's token (see `ibkr-sync`).

## 5. Pre-merge checks

- Run the `security-review` skill on `git diff origin/main...HEAD` (it has a frontend section).
- API changes are reflected in `backend/openapi.yaml`, `frontend/packages/core/src/api/schema.d.ts`, the core hooks/UI that use them, and `postman/TradeDash.postman_collection.json`.
- New migrations come after the highest one on `main`, and none was modified: `git diff --name-status origin/main...HEAD -- backend/src/main/resources/db/migration` shows only `A` lines.
- `README.md` / `SETUP.md` / `.env.example` mention any new env var (backend) or `VITE_*` variable (frontend).

## 6. Merge (confirm first)

Write commit messages and PR descriptions without any Claude attribution (no "Generated with Claude Code", `Co-Authored-By: Claude` or `Claude-Session:` lines); see Rules in `CLAUDE.md`.


Open a pull request into `main` so CI runs and the history keeps a review record; merge only when all three CI jobs are green. Merging pushes to `main`, which runs CD and publishes `:main` / `:latest` images.

## 7. Version and tag (confirm first)

```bash
git checkout main && git pull --ff-only
# set version = "X.Y.Z" in backend/build.gradle.kts and "version": "X.Y.Z" in frontend/apps/web/package.json
git commit -m "Release vX.Y.Z" -- backend/build.gradle.kts frontend/apps/web/package.json
git tag -a vX.Y.Z -m "vX.Y.Z: <one-line summary>"
git push origin main vX.Y.Z
```

The tag push starts CD; check the run in the repository's Actions tab and that both `:X.Y.Z` images appear under Packages. Don't build and push images by hand. Then set the backend to the next `-SNAPSHOT` (e.g. `0.2.0-SNAPSHOT`) in a follow-up commit.

## 8. Deploy on the target machine

Either `git pull && docker compose up -d --build`, or pull the published images (`ghcr.io/<owner>/tradedash-backend:X.Y.Z` and `…/tradedash-frontend:X.Y.Z`) and point compose at them. Check `/health` on 8080, `/healthz` on 3000, and the logs. Flyway migrates on startup; back up first if the release has a destructive migration: `docker compose exec postgres sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' > backup.sql` (keep the dump out of git).

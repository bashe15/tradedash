---
name: release
description: Cut a TradeDash release (full test suite, Docker image build, smoke test, merge to main, version bump and git tag). Use when asked to release, ship, tag a version, or merge a finished branch into main.
---

# Release

Merging to `main`, pushing a tag and pushing `main` are visible to everyone and hard to undo: **confirm with the developer before each of those steps**. Everything before them can run freely.

Versioning: `version` in `backend/build.gradle.kts` (currently `0.0.1-SNAPSHOT`) and git tags `vMAJOR.MINOR.PATCH` (none exist yet; the first one will be `v0.1.0` unless told otherwise). Ask which bump if it isn't stated.

## 1. Clean branch

```bash
git status --short             # must be empty apart from intended changes; never `git add -A` (.env must stay untracked)
git fetch origin && git log --oneline origin/main..HEAD
```

## 2. Tests (must be green, no skipped or disabled tests to get there)

From `backend/`:

```bash
docker run --rm -e JAVA_TOOL_OPTIONS=-XX:UseSVE=0 -v "$PWD":/workspace -v tradedash-gradle-cache:/home/gradle/.gradle \
  -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -e TESTCONTAINERS_RYUK_DISABLED=true -w /workspace gradle:8.12-jdk21-alpine gradle test --no-daemon
```

## 3. Docker build and smoke test

```bash
docker build -t tradedash-backend backend/        # Dockerfile builds with -x test, so step 2 is the only test gate
docker compose up -d --build
docker compose ps                                  # backend "healthy"
curl -s localhost:8080/health                      # {"status":"UP","database":"UP"}
docker compose logs backend | grep -iE 'flyway|error'   # migrations applied, no errors
```

Optionally run the Postman collection folders `0.`-`4.` (a real IBKR sync needs the developer's token; see `ibkr-sync`).

## 4. Pre-merge checks

- Run the `security-review` skill on `git diff origin/main...HEAD`.
- `backend/openapi.yaml` and `postman/TradeDash.postman_collection.json` match any route changes.
- New migrations are numbered after the highest one on `main`, and no existing migration was modified: `git diff --name-status origin/main...HEAD -- backend/src/main/resources/db/migration` shows only `A` lines.
- `SETUP.md` / `.env.example` mention any new env var.

## 5. Merge (confirm first)

Prefer a pull request into `main` so the history keeps a review record, then merge it. Without a PR:

```bash
git checkout main && git pull --ff-only
git merge --no-ff <branch> -m "Merge <branch>"
```

## 6. Version and tag (confirm first)

```bash
# set version = "X.Y.Z" (drop -SNAPSHOT) in backend/build.gradle.kts
git commit -m "Release vX.Y.Z" -- backend/build.gradle.kts
git tag -a vX.Y.Z -m "vX.Y.Z: <one-line summary>"
git push origin main vX.Y.Z
docker build -t tradedash-backend:X.Y.Z -t tradedash-backend:latest backend/
```

Then bump to the next `-SNAPSHOT` (e.g. `0.2.0-SNAPSHOT`) in a follow-up commit.

## 7. Deploy on the target machine

`git pull && docker compose up -d --build`, then check `/health` and the logs. Flyway migrates on startup; back up first if the release has a destructive migration: `docker compose exec postgres sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' > backup.sql` (keep the dump out of git).

---
name: database-change
description: Change the TradeDash PostgreSQL schema or persistence code (new Flyway migration, Exposed table mapping in Tables.kt, repository and port, Testcontainers tests). Use when adding or altering tables, columns, indexes or constraints.
---

# Database change (Flyway + Exposed R2DBC)

Flyway owns the schema; Exposed only describes it. Both must change together.

## 1. Migration

- Add `backend/src/main/resources/db/migration/V<next>__<snake_case_description>.sql`. List the folder to find the next number (`V1`..`V5` exist today). Never edit or rename an applied migration: Flyway fails startup with a checksum error.
- Start with a one-line `--` comment saying why. Use `TIMESTAMPTZ` for instants, `NUMERIC(28,10)` for money/quantities/FX rates (never float), `UUID` keys, `VARCHAR(3)` for currency codes.
- Imported broker data must stay idempotent: keep/extend the unique constraints `uq_executions_broker_ext (broker, external_execution_id)` and `uq_cash_tx_broker_ext (broker, external_tx_id)`; inserts use `insertIgnore`.
- Adding a NOT NULL column to a table with data: add it with a `DEFAULT` or backfill in the same migration.
- Destructive steps (DROP COLUMN/TABLE) lose real imported trades: call them out to the developer before committing.

Migrations run over JDBC at startup (`migrateDatabase` in `infrastructure/config/Database.kt`) before Ktor takes traffic.

## 2. Exposed mapping

Paths below are under `backend/src/main/kotlin/com/tradedash/infrastructure/adapter/outbound/persistence/`.

- Update or add the `internal object XxxTable : Table("xxx")` in `Tables.kt`. Column types: `javaUUID`, `varchar(n)`, `decimal(name, 28, 10)`, `timestampWithTimeZone`, `date`, `.nullable()`, `.databaseGenerated()` for DB defaults. Don't call `SchemaUtils.create`.
- Repository: `class ExposedXxxRepository(db: R2dbcDatabase) : ExposedRepository(db), XxxRepositoryPort`. Wrap every query in `tx { }` (from `ExposedSupport.kt`, a `suspendTransaction`); return lists as `Flow` via its `flowOf { }` helper; use `isIntegrityViolation()` to turn a unique-key clash into a domain exception; use `.forDb()` helpers for `BigDecimal`/`Instant`. Map rows to domain models inside the repository.
- New port: `application/port/outbound/XxxRepositoryPort.kt` with `suspend` functions only, domain types only.
- Wire it in `persistenceModule` in `infrastructure/config/Modules.kt`: `singleOf(::ExposedXxxRepository) { bind<XxxRepositoryPort>() }`.
- Add an in-memory fake to `backend/src/test/kotlin/com/tradedash/support/InMemoryAdapters.kt` if services will use the port.

## 3. Tests

- Repository tests go in `RepositoriesIntegrationTest` (or a new class) extending `PostgresTestBase`: real Postgres 16 via Testcontainers with all migrations applied, so the test also proves the migration runs.
- **Add any new table to the `TRUNCATE` list in `PostgresTestBase.cleanDatabase()`** or tests will leak rows into each other.
- Run the suite with the Docker command in `CLAUDE.md` (Testcontainers needs the Docker socket).

## 4. Verify on a real database

```bash
docker compose up --build -d backend
docker compose logs backend | grep -i flyway         # "Successfully applied 1 migration ... v6"
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "\d <table>"'
```

If an endpoint's response shape changed, also follow the `add-endpoint` skill's contract step (openapi.yaml + Postman).

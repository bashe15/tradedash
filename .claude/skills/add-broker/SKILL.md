---
name: add-broker
description: Add a new broker integration to TradeDash (e.g. Trading 212) as a BrokerReportPort adapter that reuses the IBKR import, normalization and dedupe flow, with its own Koin module, credentials handling, fixtures and tests, plus the frontend changes (account form, credentials panel, broker labels). Use when integrating any broker other than IBKR.
---

# Add a broker

The sync pipeline is broker-agnostic. A broker only has to implement one outbound port; everything after it (FX normalization, idempotent insert, FIFO rebuild, `SyncRun` bookkeeping, scheduler, `/api/sync`) is shared and already done by `SyncBrokerService`.

```
BrokerReportPort.fetchReport(account, credentials, range)  ->  BrokerReport(executions, cashTransactions)
      |  (your adapter)                                         |
      v                                                         v
  SyncBrokerService: ReportNormalizer -> insertIfAbsent (unique broker+externalId) -> RebuildClosedTrades -> SyncRun
```

Use the IBKR adapter (`infrastructure/adapter/outbound/ibkr/`) as the reference implementation. Paths are under `backend/src/main/kotlin/com/tradedash/`.

## 1. Broker type

`BrokerType` in `domain/valueobject/Enums.kt` already has `IBKR` and `TRADING_212`. Add a new value only for a new broker; it's stored as text in `broker_accounts.broker_type` and `executions.broker` (VARCHAR 32), so no migration is needed unless you add broker-specific columns. Add the value to the `BrokerType` enum in `backend/openapi.yaml` too.

## 2. Adapter: `infrastructure/adapter/outbound/<broker>/`

(`trading212/` already exists with a `.gitkeep`.)

- `XxxBrokerReportAdapter : BrokerReportPort` with `override val broker = BrokerType.XXX`.
- `fetchReport` gets **decrypted** credentials from the database (`credentials.token.value`, optional `credentials.queryId`); expiry was already checked. Never take tokens from env vars or config.
- Map each fill to `BrokerExecution` and each dividend/fee/deposit/withholding to `BrokerCashTransaction`:
  - `externalId` = the broker's stable unique id for that row (IBKR uses `tradeID`/`ibExecID`; T212 its order/transaction id). This is the dedupe key: it must be identical on every re-fetch, or re-syncs will create duplicates.
  - `quantity` positive, `side` BUY/SELL, `fee` non-negative, cash `amount` signed from the account's view, amounts as `BigDecimal` (parse strings directly, never via `Double`).
  - `currency` = the trade's own currency; set `fxRateToBase` only if the broker supplies it. Base-currency conversion is done by `ReportNormalizer`, not the adapter.
  - Filter to `range` when given; dedupe within the report (`LinkedHashMap` by `externalId`, as IBKR does when merging windows).
- HTTP: Ktor client (CIO), a dedicated client created in the module (see `ibkrHttpClient`). Put the client behind a small gateway interface (like `FlexHttpGateway`) so tests can fake it. Honor rate limits (T212: retry 429 using `Retry-After`/`x-ratelimit-reset`; one shared limiter per broker like `IbkrRateLimiter`).
- Errors: throw an exception whose message is safe to store in `sync_runs.error_message` and show the user. **Never include the token, an Authorization header, the request URL with credentials, or a raw response body** (see `IbkrFlexException` and the comment in `FlexHttpGateway.kt`). Say what the user should change when it's a configuration problem.
- Parse XML only through `SecureXml` (XXE-safe); CSV with Apache Commons CSV (already a dependency).
- Settings that aren't secrets (base URL, live/demo, time zone) go in a `XxxProperties` data class read in `AppConfig.from` from `application.yaml` with a `$ENV_VAR:default`, and in `docker-compose.yml` + `.env.example`.

## 3. Koin module: `infrastructure/config/Modules.kt`

```kotlin
val trading212Module = module {
    single(named("t212")) { t212HttpClient(get()) } withOptions { onClose { it?.close() } }
    single<BrokerReportPort> { Trading212BrokerReportAdapter(/* ... */) }
}
```

Add it to the default `brokers` list in **both** `appModules(...)` and `Application.configureApplication(...)` (`ApplicationSetup.kt`): `listOf(ibkrModule, trading212Module)`. `SyncBrokerService` receives `getAll<BrokerReportPort>()` and fails fast if two adapters claim the same `BrokerType`. Accounts of brokers without an adapter are reported as skipped `BROKER_NOT_SUPPORTED`.

## 4. Credentials rules

`BrokerCredentialsService.save` requires `queryId` only for IBKR. If the new broker needs a second secret (T212 has API key **and** secret), decide with the developer how to store it: either encode both in the encrypted token field, or add an encrypted column via a migration (`database-change` skill) and extend `SecretCipher` usage in `ExposedBrokerCredentialsRepository`. Never add a plaintext secret column. Update `SaveCredentialsRequest`, openapi.yaml and the Postman `3. Broker credentials` folder accordingly.

## 5. Frontend (`frontend/`)

The UI already lists `TRADING_212` but marks it as not syncable. For any broker:

1. `pnpm gen:api` after changing `openapi.yaml`, so `BrokerType` and `SaveCredentialsRequest` in `packages/core/src/api/schema.d.ts` include the new value and fields. Commit the file.
2. `apps/web/src/features/accounts/components/RegisterAccountForm.tsx`: add the `<option>` (or drop the "(sync not available yet)" note once the adapter ships).
3. `apps/web/src/features/accounts/components/CredentialsPanel.tsx`: the form branches on `isIbkr` (Flex token + Query ID). Add the new broker's fields, e.g. T212 API key and secret, both `type="password" autoComplete="off"`, with labels saying where to find them. Never show a saved secret again; after saving show only `tokenHint`.
4. Broker display names: `apps/web/src/shared/ui/FilterBar.tsx` maps `brokerType` to a label with a two-way ternary; replace it with a lookup that covers every `BrokerType`. Search for other `=== "IBKR"` checks: `grep -rn '"IBKR"' frontend/apps frontend/packages`.
5. Nothing else changes: sync, stats and trades hooks in `@tradedash/core` are broker-agnostic.
6. `pnpm typecheck && pnpm build`, then try it at http://localhost:3000/accounts.

## 6. Tests and fixtures

- Anonymized sample payloads in `backend/src/test/resources/fixtures/<broker>/` (no real account numbers, names or tokens).
- Parser/mapper tests (model: `IbkrFlexStatementParserAndMapperTest`), client tests with a fake gateway (`IbkrFlexClientTest`), adapter test (`IbkrBrokerReportAdapterTest`).
- End to end: extend `SyncEndToEndIntegrationTest` / `SyncApiIntegrationTest` by passing a fake module, e.g. `apiTest(brokers = listOf(module { single<BrokerReportPort> { fake } }))`, and assert a second sync inserts 0 rows.
- Run the full suite (command in `CLAUDE.md`), then `docker build -t tradedash-backend backend/`.

## 7. Docs

Update `SETUP.md` and `README.md` (how to get credentials, and that the broker can be added on the Accounts page), `.env.example` (non-secret settings with placeholder values), `backend/Claude.md` broker section, and the `ibkr-sync`-style troubleshooting if useful.

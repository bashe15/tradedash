# Backend Engineering Guidelines (`backend/`)

## Role & Context
You are building the backend service for a personal trading analytics and portfolio dashboard. The service ingests trade, dividend, and cash transaction reports from **Interactive Brokers (IBKR)** and **Trading 212**, normalizes and deduplicates them into a local **PostgreSQL** database, computes portfolio and trading statistics, and exposes a REST API consumed by Web and Mobile clients.

---

## Tech Stack & Runtime Decisions
- **Language**: Kotlin (JVM 21+) — chosen to provide first-class `kotlinx.coroutines` (`suspend` functions and `Flow`) across the entire reactive pipeline while remaining 100% interoperable with Java libraries. *(If mixing Java classes, keep coroutine orchestration in Kotlin use cases/adapters).*
- **Framework**: **Ktor 3** server (Netty engine), plugins: ContentNegotiation (kotlinx.serialization JSON), StatusPages (RFC 9457 problem responses), CORS, CallLogging, Swagger UI. No Spring.
- **Dependency Injection**: **Koin** (`koin-ktor`, `KoinIsolated` plugin). All wiring lives in `infrastructure/config/Modules.kt`; `appModules(config, brokers)` is the production graph, and tests pass their own `brokers` modules to swap adapters. Use constructor injection only; never call Koin from `domain/` or `application/`.
- **Configuration**: `src/main/resources/application.yaml` (each value names its env var), read once into the `AppConfig` data class (`infrastructure/config/AppConfig.kt`).
- **Database & Persistence**:
  - PostgreSQL 16+ (running in its own dedicated container).
  - **Exposed 1.x over R2DBC** (`exposed-r2dbc` + `r2dbc-postgresql` + `r2dbc-pool`) for non-blocking, type-safe SQL. Table mappings in `persistence/Tables.kt`; every query runs in `suspendTransaction`.
  - **Flyway** (running over JDBC during startup) for deterministic SQL schema migrations. Migrations own the schema; Exposed never creates tables.
- **HTTP Client**: Ktor client (CIO engine) with coroutine-native `suspend` calls.
- **XML/CSV Parsing**: the JDK's streaming StAX parser (XXE-protected, see `ibkr/SecureXml.kt`) for IBKR Flex XML statements; Apache Commons CSV / OpenCSV for Trading 212 CSV exports.
- **API Documentation**: hand-written OpenAPI 3 spec in `backend/openapi.yaml`, served by Swagger UI at `/swagger-ui`. Update it whenever REST endpoints or DTOs change (the frontend generates TypeScript types from it).
- **Testing**: JUnit 5, MockK, `kotlinx-coroutines-test`, Ktor `testApplication` for the HTTP layer, and **Testcontainers** (PostgreSQL) for integration tests.

---

## Containerization & Docker Requirements (MANDATORY)

Containerization is a **first-class, critical requirement**. The backend **must** run as its own standalone Docker container (`tradedash-backend`), isolated from the PostgreSQL container (`tradedash-postgres`) and the Frontend container (`tradedash-frontend`).

1. **`backend/Dockerfile` (Multi-Stage Build)**:
   - **Stage 1 (`builder`)**: Use `gradle:8-jdk21-alpine` (or `eclipse-temurin:21-jdk-alpine` with `./gradlew`). Copy `build.gradle.kts`, `settings.gradle.kts`, and `gradle/` first to leverage Docker layer caching for dependencies, then copy `src/` and `openapi.yaml` and run `gradle buildFatJar --no-daemon`.
   - **Stage 2 (`runner`)**: Use a lightweight `eclipse-temurin:21-jre-alpine` image. Run as a non-root user (`tradedash:tradedash`), copy the built fat JAR from the builder stage, expose port `8080`, configure JVM container memory flags (`-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0`), and include a container `HEALTHCHECK` against `/health`.
2. **`backend/.dockerignore`**:
   - Exclude `.gradle/`, `build/`, `.git/`, `.idea/`, `*.log`, and `.env*` files to keep build contexts small and prevent leaking secrets.
3. **Standalone & Compose Orchestration**:
   - Ensure all configuration (DB host/credentials, broker API keys, CORS origins) is injected via environment variables (`DATABASE_R2DBC_URL`, `DATABASE_JDBC_URL`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `CREDENTIALS_ENCRYPTION_KEY`, etc.). Broker tokens are not env vars: they are stored per account in the database, AES-256-GCM encrypted. The backend container connects cleanly to the `postgres` container over a shared Docker bridge network.

---

## Architecture: Strict Hexagonal (Ports & Adapters)

Maintain strict dependency direction: **`infrastructure` $\rightarrow$ `application` $\rightarrow$ `domain`**.

```text
backend/
├── Dockerfile                  # CRITICAL: Multi-stage production Dockerfile (Gradle build -> JRE runtime)
├── .dockerignore
├── build.gradle.kts
├── settings.gradle.kts
└── src/
    ├── main/
    │   ├── kotlin/com/tradedash/
    │   │   ├── domain/                 # ZERO Ktor, Koin, Exposed, R2DBC, serialization, or framework imports!
    │   │   │   ├── model/              # Trade, Execution, Position, Dividend, CashTransaction, SyncRun
    │   │   │   ├── valueobject/        # Money, Currency, Ticker, BrokerType, PnL, DateRange
    │   │   │   └── service/            # Pure domain calculators (FIFO/LIFO PnL matcher, MetricsEngine)
    │   │   ├── application/            # Orchestration & Interfaces (depends ONLY on domain)
    │   │   │   ├── port/
    │   │   │   │   ├── inbound/        # SyncBrokerUseCase, GetDashboardMetricsUseCase, GetTradesUseCase
    │   │   │   │   └── outbound/       # TradeRepositoryPort, BrokerReportPort, FxRatePort
    │   │   │   └── usecase/            # Interactor implementations using `suspend` functions
    │   │   └── infrastructure/         # Framework, DB, & External API adapters
    │   │       ├── adapter/
    │   │       │   ├── inbound/
    │   │       │   │   ├── rest/       # Ktor routes, @Serializable DTOs, StatusPages problem mapping
    │   │       │   │   └── scheduler/  # Coroutine-based scheduled background syncs
    │   │       │   └── outbound/
    │   │       │       ├── persistence/# Exposed table mappings + repositories, Domain mappers
    │   │       │       ├── ibkr/       # IBKR Flex Web Service client + XML parser
    │   │       │       └── trading212/ # Trading 212 REST client + CSV/JSON parser
    │   │       └── config/             # Koin modules (connecting UseCases to Ports), AppConfig, Ktor setup
    │   └── resources/
    │       ├── application.yaml
    │       └── db/migration/           # V1__init_schema.sql, etc.
    └── test/
        ├── kotlin/com/tradedash/
        │   ├── domain/                 # Fast, pure unit tests for PnL & statistics math
        │   └── infrastructure/         # Parser tests with fixture payloads + Testcontainers DB tests
        └── resources/fixtures/         # Anonymized sample IBKR XML & Trading 212 CSV/JSON responses
```

### Architectural Rules (Non-Negotiable)
1. **Pure Domain**: Never annotate `domain/` classes with `@Serializable` or reference Exposed tables or Koin. Map between persistence/API DTOs and domain objects inside `infrastructure/`.
2. **All I/O Must Suspend**: Every outbound port method that touches a database or external HTTP API must be declared as a `suspend` function (or return a `Flow`). Never call `.block()`.
3. **Financial Precision**: Always use `BigDecimal` (never `Double` or `Float`) for prices, quantities, fees, FX rates, and P&L calculations. Define a standard `MathContext` and rounding mode (`RoundingMode.HALF_EVEN`).

---

## Broker Integration Specifications

### 1. Interactive Brokers (IBKR) — Flex Web Service
- **Mechanism**: Asynchronous two-step XML report retrieval (NOT the Client Portal Gateway, so no local TWS/Gateway process is required).
- **Step 1 (Request Report)**: `GET https://ndcdyn.interactivebrokers.com/AccountManagement/FlexWebService/SendRequest?t={FLEX_TOKEN}&q={QUERY_ID}&v=3`
  - Parse XML `<FlexStatementResponse>` to extract `<ReferenceCode>`.
- **Step 2 (Poll Statement)**: `GET https://ndcdyn.interactivebrokers.com/AccountManagement/FlexWebService/GetStatement?q={REFERENCE_CODE}&t={FLEX_TOKEN}&v=3`
  - Implement exponential backoff polling (e.g., wait 3–5s initially) when IBKR returns error codes `1019` (Statement generation in progress) or `1018` (Too many requests).
  - Respect pacing limits: max 1 request/second, max 10 requests/minute.
- **Data Mapping**: Parse `<Trade>`, `<CashTransaction>`, and `<OpenPosition>` elements into normalized domain models. Use IBKR's `tradeID` / `ibExecID` as the idempotency key.

### 2. Trading 212 — Public API (`v0`)
- **Base URLs**:
  - Live: `https://live.trading212.com/api/v0`
  - Demo: `https://demo.trading212.com/api/v0`
- **Authentication**: HTTP Basic Auth header: `Authorization: Basic Base64("{API_KEY}:{API_SECRET}")`.
- **Implementation** (`infrastructure/adapter/outbound/trading212/`, Koin `trading212Module`): `Trading212BrokerReportAdapter` reads the account's `apiKey`/`apiSecret` (encrypted in the database, `Trading212Fields`), and pages `GET /api/v0/equity/history/orders`, `/api/v0/history/dividends` and `/api/v0/history/transactions` (`limit=50`, cursor via `nextPagePath`, only followed when it is a path on the same endpoint) in parallel. With a date range, paging stops after the first page entirely older than the range (history is newest first). The account currency (`/equity/account/summary`, fallback `/account/info`) and the instrument list (`/equity/metadata/instruments`) are only fetched when items don't name their currency.
- **Host**: `TRADING212_BASE_URL` (`tradedash.trading212.base-url`, default `https://live.trading212.com`; demo keys need `https://demo.trading212.com`).
- **Rate limits**: `Trading212RateLimiter` (one per app) spaces calls per endpoint (history 10 s, account summary 5 s, account info 30 s, instruments 50 s); `Trading212Client` retries 429 at `Retry-After` / `x-ratelimit-reset`, 408/5xx/network errors with backoff, at most `maxAttempts` (5) with each wait capped at 70 s. 401/403/404 fail at once with a `Trading212Exception` saying what to change (new key, which permission). Redirects are not followed; messages never contain the key, secret, header or a response body.
- **Mapping** (`Trading212JsonParser` + `Trading212ActivityMapper`, KDoc lists the assumptions): both the current `{order, fill}` and the legacy flat order shape; numbers read from the JSON text into `BigDecimal`; only filled items; sells may be negative, quantity made positive; `AAPL_US_EQ` -> `AAPL`, `VUSAl_EQ` -> `VUSA`; GBX -> GBP; fee = |sum of taxes| converted to the trade currency with `walletImpact.fxRate` (direction reconciled against `netValue`), which is also passed as `fxRateToBase` when the T212 account currency is the TradeDash base currency. Idempotency keys: `fill-<id>` / `order-<id>`, `dividend-<reference>`, `tx-<reference>`.
- Fixtures: `src/test/resources/fixtures/trading212/`.

---

## Database & Analytics Conventions
- **Idempotency**: Enforce a composite unique constraint `(broker, external_execution_id)` on trades/transactions so re-running a sync never creates duplicate records.
- **Multi-Currency Support**: Store original trade currency (`original_currency`, `original_price`, `original_fee`) alongside converted base currency values (`base_currency`, `fx_rate_to_base`) so metrics can be aggregated cleanly in a single reporting currency (e.g., `EUR` or `USD`).
- **Core Metrics Engine (`domain/service/`)**:
  - Realized P&L (FIFO lot matching across partial fills/exits), Unrealized P&L, Win Rate %, Profit Factor ($\frac{\text{Gross Profit}}{\text{Gross Loss}}$), Expectancy, Max Drawdown %, Cumulative Equity Curve, and Daily/Monthly P&L aggregations.

---

## Development & Verification Workflow
1. Run the tests after any domain or adapter change. No local JDK/Gradle is needed: `docker run --rm -e JAVA_TOOL_OPTIONS=-XX:UseSVE=0 -v "$PWD":/workspace -v tradedash-gradle-cache:/home/gradle/.gradle -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e TESTCONTAINERS_RYUK_DISABLED=true -w /workspace gradle:8.12-jdk21-alpine gradle test --no-daemon` from `backend/`.
2. Update `openapi.yaml` whenever REST endpoints or DTOs change so the frontend client stays in sync.
3. **Verify Docker Build**: Run `docker build -t tradedash-backend .` inside `backend/` to confirm the multi-stage backend container builds cleanly before completing any milestone.
4. Never commit real IBKR tokens, Trading 212 API keys or `CREDENTIALS_ENCRYPTION_KEY`. IBKR tokens are saved per account through `PUT /api/accounts/{id}/credentials`.
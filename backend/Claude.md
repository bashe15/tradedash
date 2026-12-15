# Backend Engineering Guidelines (`backend/`)

## Role & Context
You are building the backend service for a personal trading analytics and portfolio dashboard. The service ingests trade, dividend, and cash transaction reports from **Interactive Brokers (IBKR)** and **Trading 212**, normalizes and deduplicates them into a local **PostgreSQL** database, computes portfolio and trading statistics, and exposes a REST API consumed by Web and Mobile clients.

---

## Tech Stack & Runtime Decisions
- **Language**: Kotlin (JVM 21+) — chosen to provide first-class `kotlinx.coroutines` (`suspend` functions and `Flow`) across the entire reactive pipeline while remaining 100% interoperable with Java libraries. *(If mixing Java classes, keep coroutine orchestration in Kotlin use cases/adapters).*
- **Framework**: Spring Boot 3.x+ (WebFlux + Kotlin Coroutines support).
- **Database & Persistence**:
  - PostgreSQL 16+ (running in its own dedicated container).
  - Spring Data R2DBC with `r2dbc-postgresql` for non-blocking database access.
  - **Flyway** (running over JDBC during startup) for deterministic SQL schema migrations.
- **HTTP Client**: Spring `WebClient` with `.awaitSingle()` / `.awaitBody()` coroutine extensions.
- **XML/CSV Parsing**: Jackson XML (`jackson-dataformat-xml`) for IBKR Flex XML statements; Apache Commons CSV / OpenCSV for Trading 212 CSV exports.
- **API Documentation**: `springdoc-openapi-starter-webflux-ui` to auto-generate an OpenAPI 3 specification at `/v3/api-docs` (used by the frontend to generate TypeScript types).
- **Testing**: JUnit 5, MockK, `kotlinx-coroutines-test`, and **Testcontainers** (PostgreSQL) for integration tests.

---

## Containerization & Docker Requirements (MANDATORY)

Containerization is a **first-class, critical requirement**. The backend **must** run as its own standalone Docker container (`tradedash-backend`), isolated from the PostgreSQL container (`tradedash-postgres`) and the Frontend container (`tradedash-frontend`).

1. **`backend/Dockerfile` (Multi-Stage Build)**:
   - **Stage 1 (`builder`)**: Use `gradle:8-jdk21-alpine` (or `eclipse-temurin:21-jdk-alpine` with `./gradlew`). Copy `build.gradle.kts`, `settings.gradle.kts`, and `gradle/` first to leverage Docker layer caching for dependencies, then copy `src/` and run `./gradlew bootJar --no-daemon`.
   - **Stage 2 (`runner`)**: Use a lightweight `eclipse-temurin:21-jre-alpine` image. Run as a non-root user (`spring:spring`), copy the built fat JAR from the builder stage, expose port `8080`, configure JVM container memory flags (`-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0`), and include a container `HEALTHCHECK` against `/actuator/health`.
2. **`backend/.dockerignore`**:
   - Exclude `.gradle/`, `build/`, `.git/`, `.idea/`, `*.log`, and `.env*` files to keep build contexts small and prevent leaking secrets.
3. **Standalone & Compose Orchestration**:
   - Ensure all configuration (DB host/credentials, broker API keys, CORS origins) is injected via environment variables (`SPRING_R2DBC_URL`, `SPRING_FLYWAY_URL`, `IBKR_FLEX_TOKEN`, `T212_API_KEY`, etc.) so the backend container connects cleanly to the `postgres` container over a shared Docker bridge network.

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
    │   │   ├── domain/                 # ZERO Spring, R2DBC, Jackson, or framework imports!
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
    │   │       │   │   ├── rest/       # WebFlux Controllers, DTOs, GlobalExceptionHandler
    │   │       │   │   └── scheduler/  # Optional scheduled background syncs
    │   │       │   └── outbound/
    │   │       │       ├── persistence/# R2DBC entities, repositories, Flyway config, Domain mappers
    │   │       │       ├── ibkr/       # IBKR Flex Web Service client + XML parser
    │   │       │       └── trading212/ # Trading 212 REST client + CSV/JSON parser
    │   │       └── config/             # Spring Bean wiring (connecting UseCases to Ports)
    │   └── resources/
    │       ├── application.yml
    │       └── db/migration/           # V1__init_schema.sql, etc.
    └── test/
        ├── kotlin/com/tradedash/
        │   ├── domain/                 # Fast, pure unit tests for PnL & statistics math
        │   └── infrastructure/         # Parser tests with fixture payloads + Testcontainers DB tests
        └── resources/fixtures/         # Anonymized sample IBKR XML & Trading 212 CSV/JSON responses
```

### Architectural Rules (Non-Negotiable)
1. **Pure Domain**: Never annotate `domain/` classes with `@Table`, `@Entity`, `@Component`, or `@JsonProperty`. Map between persistence/API DTOs and domain objects inside `infrastructure/`.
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
- **Ingestion Strategy**:
  - Prefer historical CSV export requests (`POST /equity/history/exports` $\rightarrow$ poll `GET /equity/history/exports` $\rightarrow$ download CSV) for bulk backfills, or paginate `/equity/history/orders`, `/equity/history/dividends`, and `/equity/history/transactions`.
  - Implement rate-limit handling (HTTP `429` retry with backoff using `Retry-After` / `x-ratelimit-reset` headers when present, plus conservative client-side throttling).
  - Normalize Trading 212 action types (`Market buy`, `Limit sell`, `Dividend (Dividend)`, etc.) and use T212's unique order/transaction ID as the idempotency key.

---

## Database & Analytics Conventions
- **Idempotency**: Enforce a composite unique constraint `(broker, external_execution_id)` on trades/transactions so re-running a sync never creates duplicate records.
- **Multi-Currency Support**: Store original trade currency (`original_currency`, `original_price`, `original_fee`) alongside converted base currency values (`base_currency`, `fx_rate_to_base`) so metrics can be aggregated cleanly in a single reporting currency (e.g., `EUR` or `USD`).
- **Core Metrics Engine (`domain/service/`)**:
  - Realized P&L (FIFO lot matching across partial fills/exits), Unrealized P&L, Win Rate %, Profit Factor ($\frac{\text{Gross Profit}}{\text{Gross Loss}}$), Expectancy, Max Drawdown %, Cumulative Equity Curve, and Daily/Monthly P&L aggregations.

---

## Development & Verification Workflow
1. Run `./gradlew test` after any domain or adapter change.
2. Verify OpenAPI spec generation (`GET /v3/api-docs`) whenever REST endpoints or DTOs change so the frontend client stays in sync.
3. **Verify Docker Build**: Run `docker build -t tradedash-backend .` inside `backend/` to confirm the multi-stage backend container builds cleanly before completing any milestone.
4. Never commit real IBKR tokens or Trading 212 API keys; load them via environment variables (`IBKR_FLEX_TOKEN`, `IBKR_QUERY_ID`, `T212_API_KEY`, `T212_API_SECRET`).
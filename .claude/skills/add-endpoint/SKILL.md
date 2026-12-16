---
name: add-endpoint
description: Add or change a REST endpoint in the TradeDash Ktor backend, end to end (use case port, service, Koin wiring, Ktor route, DTOs, error mapping, tests, openapi.yaml and the Postman collection). Use for any new or modified /api route.
---

# Add a REST endpoint (Ktor + Koin + Exposed)

Paths are relative to `backend/src/main/kotlin/com/tradedash/`. Copy the closest existing endpoint instead of inventing a pattern: `routes/UserRoutes.kt` + `UserService` for CRUD, `routes/SyncRoutes.kt` for commands with an optional body.

## 1. Application layer (no Ktor, Koin or serialization here)

1. **Inbound port** in `application/port/inbound/<Name>UseCase.kt`: an interface with `suspend` functions, plus any command/result data classes.
2. **Service** in `application/usecase/<Name>Service.kt` implementing it. Constructor-inject outbound ports (`*RepositoryPort`, `Clock`). Validate with `require(...)` (becomes 400) or throw a subclass of `ApplicationException` from `application/ApplicationExceptions.kt`.
3. New outbound needs? Add a port in `application/port/outbound/` and an adapter in `infrastructure/adapter/outbound/` (for DB work see the `database-change` skill).

## 2. Wiring: `infrastructure/config/Modules.kt`

Add to `applicationModule`:

```kotlin
singleOf(::MyThingService) { bind<MyThingUseCase>() }
```

Repositories go in `persistenceModule` the same way. Never call Koin (`get()`, `inject()`) outside `infrastructure/`.

## 3. HTTP layer: `infrastructure/adapter/inbound/rest/`

- **DTOs** in `rest/<Area>Dtos.kt`: `@Serializable` request/response classes with a `companion object { fun of(domain) }` mapper. The file starts with `@file:UseSerializers(UuidSerializer::class, InstantSerializer::class, LocalDateSerializer::class)` for UUID/Instant/LocalDate fields. Domain classes are never serialized directly.
- **Route** in `rest/routes/<Area>Routes.kt` as an extension `fun Route.myThingRoutes(useCase: MyThingUseCase)`. Use the helpers in `RequestSupport.kt`: `call.uuidParam("id")`, `call.intQuery("limit", 20)`, `call.receiveOptional<T>()` for an optional body; `call.receive<T>()` for a required one. Respond `HttpStatusCode.Created` for creates, `NoContent` for deletes, and throw `NotFoundException` for a missing resource.
- **Register** it in the `routing { }` block of `infrastructure/config/ApplicationSetup.kt`, passing the use cases with `get()`.
- **Errors**: a new `ApplicationException` defaults to 422. If it needs 404/409/403, add it to the `when` in `rest/Problems.kt`. Responses are `application/problem+json`; unknown exceptions become a 500 with no internals.
- Never put secrets, tokens or password hashes in a response DTO (see `CredentialsResponse`: masked hint only).

## 4. Tests (`backend/src/test/kotlin/com/tradedash/`)

- **Service unit test** in `application/usecase/`, using the fakes in `support/InMemoryAdapters.kt` and builders in `support/TestData.kt`.
- **API integration test** in `infrastructure/adapter/inbound/rest/`, extending `PostgresTestBase` and using `apiTest(brokers = emptyList()) { ... }` from `support/ApiTestSupport.kt` (real app, real Koin graph, Testcontainers Postgres). Cover the happy path, 400 (bad body/UUID), 404 and any 409/422. Pattern: `UserApiIntegrationTest`.
- Run (from `backend/`): the `docker run ... gradle test --no-daemon` command in `CLAUDE.md`, or `./gradlew test --tests '*MyThing*'` with a local JDK.

## 5. Contract files (same commit)

1. **`backend/openapi.yaml`**: add the path under `paths:` (keep it grouped with its siblings), request/response schemas under `components.schemas`, and reuse `components.responses` `BadRequest` / `NotFound` / `Conflict` and the `UserId` / `AccountId` parameters. The frontend generates its types from this file, so field names and `required` lists must match the DTOs exactly.
2. **`postman/TradeDash.postman_collection.json`**: add the request to the matching numbered folder (`0. Health`, `1. Users`, `2. Broker accounts`, `3. Broker credentials`, `4. Sync`) using `{{baseUrl}}` and existing variables (`userId`, `accountId`, ...). If it creates something, add a test script that stores the new id in a collection variable like the existing create requests do. Never put real values in token/password variables.
3. Validate both are still parseable: `python3 -c "import json;json.load(open('postman/TradeDash.postman_collection.json'))"` and `python3 -c "import yaml;yaml.safe_load(open('backend/openapi.yaml'))"`.

## 6. Verify

Rebuild and call it: `docker compose up --build -d backend`, then `curl -s localhost:8080/api/...` and check `/swagger-ui` shows the new operation.

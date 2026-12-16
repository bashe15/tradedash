---
name: security-review
description: Security checklist for TradeDash changes (broker tokens and secrets, logging, BCrypt passwords, AES-GCM credential encryption, API responses, XML parsing, SQL, committed files). Use before committing, opening a PR or releasing, and whenever code touches credentials, users, logging or broker HTTP calls.
---

# Security review

Start from the diff: `git diff origin/main...HEAD` (or `git diff --staged`). Report each finding with `file:line`, why it matters, and a fix. Read `.env` never; check only that it is untracked.

## 1. Secrets never committed

- [ ] `git ls-files | grep -E '(^|/)\.env($|\.)' | grep -v '\.env\.example$'` prints nothing. `.env` and `.env.*` stay in `.gitignore` and `backend/.dockerignore`.
- [ ] No real value for `CREDENTIALS_ENCRYPTION_KEY`, `POSTGRES_PASSWORD`, IBKR Flex tokens, query IDs tied to a real account, `T212_API_KEY`/`T212_API_SECRET` anywhere: source, tests, fixtures, docs, `.env.example` (empty or `your_..._here`/`change_me` placeholders only), `postman/*.json` (variables keep empty values), skills, `.claude/`.
- [ ] Scan the diff: `git diff origin/main...HEAD | grep -nEi '(token|secret|password|api[_-]?key|encryption_key)\s*[:=]\s*["'\'']?[A-Za-z0-9+/]{12,}'`. The only allowed test key is `PostgresTestBase.TEST_CREDENTIALS_KEY` (all zero bytes).
- [ ] Test fixtures (`src/test/resources/fixtures/`) are anonymized: no real account numbers or names.

## 2. Tokens and passwords never logged or returned

- [ ] No logger call, exception message, `toString()` or `SyncRun.errorMessage` contains a token, password, password hash, `Authorization` header, or a broker URL with credentials in the query string (IBKR puts the token in `?t=`). See `FlexCredentials.toString()` (`token=****`), `IbkrFlexException` and the comment in `FlexHttpGateway.kt` that drops client exception messages because they contain the URL.
- [ ] Raw broker response bodies are not logged or stored (they hold account data); `FlexResponseParser.nonXml` logs only the length.
- [ ] Ktor client logging, if added, must not log URLs/headers for broker clients. `CallLogging` logs only method/path of `/api/*`, never bodies; keep it that way.
- [ ] Response DTOs: credentials only as `tokenHint` (`SecretToken.masked()`); users never expose `password` or `passwordHash` (`UserApiIntegrationTest` asserts this; extend it for new fields).
- [ ] `Problems.kt`: unknown errors stay a generic 500 `"Unexpected error"`; no stack traces or SQL in problem bodies.

## 3. Passwords: BCrypt only

- [ ] Passwords go through `PasswordHasherPort` → `BCryptPasswordHasher` (cost 12, hashes start `$2a$12$`). No plaintext, no other hash, no reversible encryption.
- [ ] Length 8-72 enforced (BCrypt ignores bytes after 72). Changing a password verifies the current one (`IncorrectPasswordException` → 403).
- [ ] Comparisons use `PasswordHasherPort.matches`, never `==` on hashes.

## 4. Broker credentials encryption

- [ ] Stored only via `ExposedBrokerCredentialsRepository`, encrypted with `SecretCipher` (AES-256-GCM) using AAD `broker_credentials:<accountId>`, so a ciphertext can't be moved to another account. No new plaintext secret column.
- [ ] The app must keep refusing to start with a missing or non-32-byte key (`SecretCipher` `require`s); don't add a fallback or default key.
- [ ] Decryption failure maps to `CredentialsUnreadableException`, never a crash that prints the ciphertext.

## 5. Input, parsing, SQL

- [ ] XML parsed only via `SecureXml.reader` (external entities/DTDs off). No new `DocumentBuilderFactory`/`XMLInputFactory` with defaults.
- [ ] SQL through Exposed DSL; any `exec("...")` uses constants only, never string-interpolated user input.
- [ ] Path/query params parsed with `uuidParam`/`intQuery`; request DTOs validated with `require` (→ 400). Money as `BigDecimal`.

## 6. Exposure

- [ ] Postgres port stays bound to `127.0.0.1:5432` in `docker-compose.yml`; containers run as non-root (`tradedash` user in the Dockerfile).
- [ ] CORS origins come from `CORS_ALLOWED_ORIGINS`; no `anyHost()`.
- [ ] There is no authentication yet (all `/api` routes are open). Flag any change that makes the backend reachable beyond localhost/a private network, and any new endpoint that returns broker data, as needing auth first.
- [ ] New dependencies are from Maven Central with pinned versions in `build.gradle.kts`.

## Output

List findings by severity (must fix / should fix / note). If nothing is found, say which sections you checked.

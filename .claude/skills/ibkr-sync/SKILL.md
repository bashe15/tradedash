---
name: ibkr-sync
description: Run or troubleshoot an Interactive Brokers (IBKR) Flex sync in TradeDash, from the web UI (Accounts page, Sync button) or the API (register account, store token with expiry, POST /api/sync, sync-runs), and fix Flex errors such as a query not set to XML, 1003 or an expired token. Use when importing IBKR data or when a sync FAILED or was skipped.
---

# Run an IBKR sync

Prerequisite: the stack is up and `curl -s localhost:8080/health` says `UP` (see `run-locally`).

**Never ask for, echo, log or commit the Flex token.** The developer types it into the curl command or Postman's *Current value* themselves. API responses only ever show a masked hint (`****1234`).

## In the web UI (what a user does)

Dashboard at http://localhost:3000 (Docker) or http://localhost:5173 (`pnpm dev`):

1. **Accounts** page (`/accounts`, `apps/web/src/features/accounts/`): `RegisterAccountForm` adds the account (broker, alias, base currency). Each `AccountCard` has a `CredentialsPanel`: Flex token (password field, never shown again), Flex Query ID, and the token's expiry date. After saving, it shows only the masked hint and a badge: valid until, expires soon (14 days or less), or expired.
2. **Sync all** button in the top bar on every page (`features/sync/components/SyncButton.tsx`, placed in `app/Layout.tsx`) calls `POST /api/sync` for all accounts and shows progress while the request waits (10-60 s). The result lists runs and skipped accounts with reasons.
3. **Sync history** on each account card (`SyncHistory.tsx` inside `AccountCard`) shows each run's status, counts and `errorMessage`. That message is the first thing to read when a sync FAILED; the troubleshooting table below maps it to a fix.
4. After a sync the hooks invalidate the `stats` and account queries, so Dashboard and Trades refetch on their own.

Through Docker the request goes via nginx, which allows 300 s (`proxy_read_timeout`). For a multi-year backfill that could take longer, use the API directly on port 8080.

## Through the API

### 1. Account and credentials (once per account)

```bash
# Register (skip if GET /api/accounts already lists it)
curl -s -X POST localhost:8080/api/accounts -H 'Content-Type: application/json' \
  -d '{"brokerType":"IBKR","alias":"IBKR main","baseCurrency":"EUR"}'

# Store credentials (fields per broker: GET /api/brokers). secrets.token is encrypted (AES-256-GCM, CREDENTIALS_ENCRYPTION_KEY),
# settings.queryId is required for IBKR, expiresOn = last day the token works, as IBKR showed it. PUT again to replace.
curl -s -X PUT localhost:8080/api/accounts/<account-id>/credentials -H 'Content-Type: application/json' \
  -d '{"secrets":{"token":"<flex-token>"},"settings":{"queryId":"<flex-query-id>"},"expiresOn":"YYYY-MM-DD"}'

# Check without revealing the token
curl -s localhost:8080/api/accounts/<account-id>/credentials   # secretHints.token, settings.queryId, daysUntilExpiry, expiresSoon (<=14 d), expired
```

The Flex query in IBKR Client Portal must be an **Activity Flex Query, Format XML**, covering exactly **one** account, with Trades (level of detail: Execution), Cash Transactions, Open Positions and Account Information. Full checklist: `SETUP.md` section 3A.

### 2. Sync

Requests block until the sync finishes (usually 10-60 s). Dates are inclusive UTC days; omit the body to use the Flex query's own period.

```bash
curl -s -X POST localhost:8080/api/sync -H 'Content-Type: application/json' -d '{"from":"2024-01-01","to":"2024-12-31"}'   # all accounts
curl -s -X POST localhost:8080/api/accounts/<account-id>/sync                                                               # one account, query period
curl -s 'localhost:8080/api/accounts/<account-id>/sync-runs?limit=5'
```

- Ranges over 365 days are split into 365-day windows automatically; the end is clamped to the last *completed* day in `IBKR_TIMEZONE`.
- Re-running is safe: executions/cash rows are deduplicated on `(broker, external id)`; `recordsInserted` shows only new rows. FIFO closed trades are rebuilt when new executions arrive.
- `/api/sync` returns `runs` plus `skipped` with a reason. A broker error still returns HTTP 200 with run `status: FAILED` and an `errorMessage`.
- The scheduler does the same daily (`SYNC_SCHEDULE_CRON`, default `0 0 6 * * *` UTC, last `SYNC_LOOKBACK_DAYS`=7 days).

Watch it: `docker compose logs -f backend | grep -E 'IBKR|sync'` (logs show the reference code and period, never the token).

## Troubleshooting

| Symptom | Meaning | Fix |
|---|---|---|
| skipped `NO_CREDENTIALS` | nothing stored for the account | step 1 PUT |
| skipped `TOKEN_EXPIRED`, or PUT says `expiresOn ... is in the past` | token past its expiry | developer generates a new token in IBKR (Reports > Settings > Flex Web Service) and PUTs it with the new date |
| skipped `CREDENTIALS_UNREADABLE` | `CREDENTIALS_ENCRYPTION_KEY` changed since the token was saved | restore the old key, or PUT the credentials again |
| skipped `ALREADY_RUNNING` / 409 | a sync for that account is in progress (scheduler or another request) | wait, then check sync-runs |
| skipped `BROKER_NOT_SUPPORTED` | e.g. a `TRADING_212` account; no adapter yet | see `add-broker` |
| `IBKR sent the statement as CSV/Text instead of XML` | Flex query Format is CSV/Text | Client Portal > Performance & Reports > Flex Queries > edit the query > Format **XML**; sync again (retrying alone never helps) |
| `IBKR Flex error 1003: Statement is not available` | query/token created < ~15 min ago, wrong query ID, period with no data, or a period ending today | wait 15 min, check the query ID and period |
| `The Flex query returns N IBKR accounts` | query covers several accounts | limit the query to one account in IBKR (one TradeDash account per IBKR account) |
| `did not succeed after N attempts (last: ...1018/1019...)` | IBKR busy or rate-limited (1 req/s, 10/min, shared limiter) | wait a few minutes and retry; don't loop |
| `Malformed (non-XML) response` | IBKR maintenance page / truncated body | transient, retry later |
| error 1012 / 1015 / token invalid | token revoked, wrong, or IP-restricted | regenerate token, PUT again |
| UI: sync fails with 504 after ~5 min | nginx proxy timeout on a long backfill | sync a shorter range, or call `localhost:8080/api/sync` directly |
| UI: Sync shows "Network error" | backend down, or 502 from nginx | `docker compose ps`; see `run-locally` |
| P&L missing for old positions | FIFO needs the full history | backfill with an explicit `from`/`to` covering the earliest trades |

Code to read when the table doesn't cover it: `infrastructure/adapter/outbound/ibkr/IbkrFlexClient.kt` (request/poll/retry, `IbkrErrorCodes.RETRYABLE` in `IbkrFlexException.kt`), `FlexResponseParser.kt`, `IbkrBrokerReportAdapter.kt` (windows, one-account check), `application/usecase/SyncBrokerService.kt` and `SyncAllAccountsService.kt`.

Postman alternative: `postman/TradeDash.postman_collection.json`, folders `2.`-`4.` in order; token goes in the `ibkrFlexToken` variable's Current value only.

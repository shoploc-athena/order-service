# user-service

Accounts, authentication and loyalty service of the ShopLoc platform.

## Status

Registration, login (JWT), password change at first login and merchant decision are implemented. Other features will be added in later iterations.

## Tech stack

- Java 21
- Spring Boot (Web, Security, Data JPA, Actuator)
- PostgreSQL with Flyway migrations
- Maven (wrapper included)

## Prerequisites

- JDK 21
- Git
- Docker (to run the tests)

## Line endings (Windows)

The `.gitattributes` file fixes the line endings:

- `mvnw` always uses LF.
- `mvnw.cmd` is kept exactly as the Maven wrapper generates it, with CRLF. Git stores it and checks it out as it is, without converting it (`-text`).
- The other `*.cmd` files always use CRLF.

Without these rules, Git on Windows (`core.autocrlf=true`) reported `mvnw.cmd` as modified right after the clone, although its content was the same.

The expected state is:

```text
$ git ls-files --eol mvnw mvnw.cmd
i/lf    w/lf    attr/text eol=lf      mvnw
i/crlf  w/crlf  attr/-text            mvnw.cmd
```

`i/crlf` is normal for `mvnw.cmd`: the file is stored with CRLF on purpose.

If `git status` still shows `mvnw` or `mvnw.cmd` as modified after you pull a branch that contains `.gitattributes`:

1. Look at the change before touching anything: `git diff mvnw mvnw.cmd`. If you really edited a wrapper, keep your change and stop here. If you already staged something, check it with `git diff --cached mvnw mvnw.cmd` or stash it first.
2. If the diff only shows line endings (lines identical, only `^M` differs), restore the files from Git:

```bash
git restore mvnw mvnw.cmd
git status
```

3. Only if `git ls-files --eol mvnw` shows `i/crlf` (the index itself holds CRLF for `mvnw`), renormalize `mvnw` and commit the result in a dedicated commit:

```bash
git add --renormalize mvnw
```

Do not renormalize `mvnw.cmd`, its CRLF is the expected state. Do not use `git add --renormalize .` either: it stages every tracked change, including work you did not want in the commit.

## Running the tests

The tests run against a real, throwaway PostgreSQL (same engine as in production, `postgres:16-alpine`), started automatically with Testcontainers. No database from `docker-compose` is needed, and no in-memory database is used.

**Docker must be running** before you start the tests.

```bash
./mvnw -B verify
```

The PostgreSQL container is started once per test run and shared by all the tests. The Flyway migrations are applied to it, so the tests check the real schema and constraints.

## Run locally

```bash
./mvnw spring-boot:run
```

The service listens on port 8080 by default. Check that it is up:

```bash
curl http://localhost:8080/actuator/health
```

Expected response: `{"status":"UP"}`

## Merchant Registration

`POST /api/users/merchants` (public endpoint) with `{ "email": "...", "password": "...", "firstName": "...", "lastName": "...", "storeName": "...", "storeAddress": "..." }`.

**Request validation:**
- `email`: required, valid email format, max 255 chars. Trimmed and lowercased before storage.
- `password`: required, 12–72 chars. UTF-8 encoding must not exceed 72 bytes.
- `firstName`, `lastName`: required, max 100 chars each.
- `storeName`: required, max 150 chars.
- `storeAddress`: required, max 255 chars.

**Responses:**
- `201`: `{ requestId, status: "PENDING" }` — merchant account created, pending association approval.
- `400`: validation error (see `errors` array with field names and messages).
- `409`: email already exists, `code` = `EMAIL_ALREADY_EXISTS`.

The email is trimmed and lowercased on both registration and login for consistency. Invalid email formats (e.g., with leading/trailing spaces) are rejected at validation layer.

## Authentication

`POST /api/users/auth/login` with `{ "email": "...", "password": "..." }`.

* `200`: `{ accessToken, tokenType: "Bearer", expiresIn, passwordChangeRequired }` (`expiresIn` in seconds)
* `401`: wrong email or password (same answer in both cases)
* `403`: account not allowed to log in, with `code` = `ACCOUNT_PENDING` (for a merchant: also
  `merchantRequestStatus` and `refusalReason`) or `ACCOUNT_DISABLED`

The token is signed with HS256 and carries `sub`, `city`, `role`, `permissions`, `iat`, `exp`.
When the password must be changed, it also carries `pwd_change_required: true` (see below); a normal token
does not carry this claim at all.

## Password change required at first login

A password chosen by someone else only works for the first login. This applies to the association account
created at startup (its password comes from `ASSOCIATION_ADMIN_PASSWORD`) and, later, to the agents created by an
administrator. Customers and merchants choose their own password, so they are not concerned. The rule is stored in
the column `app_user.password_change_required` (migration `V3`).
Association accounts created before this migration must change their password too.

1. Login answers `200` with `passwordChangeRequired: true`. The token (still valid 15 minutes) carries
   `pwd_change_required: true`.
2. With this token, every call except `POST /api/users/me/password` gets `403` (`application/problem+json`,
   `code` = `PASSWORD_CHANGE_REQUIRED`). The other services must apply the same rule in their own JWT filter.
3. The user changes the password; the answer contains a new, normal token, so they do not need to log in again.

### Change my password

`POST /api/users/me/password` (Bearer token) with `{ "currentPassword": "...", "newPassword": "..." }`.

- `newPassword`: 12 to 72 characters (72 bytes max in UTF-8), same rule as sign-up, and different from the current one.

**Responses:**
- `200`: `{ accessToken, tokenType, expiresIn, passwordChangeRequired: false }`. The flag is set back to `false`.
- `400`: `VALIDATION_ERROR` (new password too short or too long), `INVALID_CURRENT_PASSWORD`, or `PASSWORD_UNCHANGED`
- `401`: no valid token
- `403`: `ACCOUNT_DISABLED` / `ACCOUNT_PENDING`

The password is hashed with BCrypt and never written in the logs or in the responses.

Required environment variables (the service refuses to start without them):

| Variable | Description |
|---|---|
| `JWT_SECRET` | Secret shared by all services, at least 32 bytes. Never commit it. |
| `CITY` | City of this instance, written in every token and checked on each request. |
| `JWT_EXPIRATION_MINUTES` | Optional, 15 by default. |

## Merchant Request Management

Only users with the `VALIDATE_MERCHANTS` permission can use these routes (JWT in the `Authorization: Bearer` header).

### List merchant requests

`GET /api/users/merchant-requests?status=PENDING&page=0&size=20`

**Query parameters:**
- `status` (optional, default: `PENDING`): filter by status — `PENDING`, `ACCEPTED`, or `REFUSED`. Invalid values return 400.
- `page` (optional, default: 0): page number (0-indexed). Negative values are clamped to 0; large values are capped to prevent overflow.
- `size` (optional, default: 20): items per page. Values < 1 are clamped to 1, values > 50 are capped to 50.

**Responses:**
- `200`: paginated list of merchant requests (sorted by creation date, oldest first)
- `400`: bad request — invalid `status` or non-numeric pagination parameters
- `401`: unauthorized — no valid JWT
- `403`: forbidden — missing `VALIDATE_MERCHANTS` permission

**Response fields (per request):**
- `id`: UUID of the subscription request
- `firstName`, `lastName`: merchant's name
- `storeName`: name of the store
- `storeAddress`: store address
- `status`: current status (`PENDING`, `ACCEPTED`, `REFUSED`)
- `createdAt`: request creation timestamp
- `reviewedAt`: review timestamp (null if not yet reviewed)
- `refusalReason`: reason for refusal if status is `REFUSED` (null otherwise)

No sensitive data (email, password hash) is ever exposed.

**Example:**
```bash
curl -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/users/merchant-requests?status=PENDING&size=20"
```

### Get merchant request detail

`GET /api/users/merchant-requests/{id}`

**Responses:**
- `200`: request details (same fields as list endpoint)
- `401`: unauthorized — no valid JWT
- `403`: forbidden — missing `VALIDATE_MERCHANTS` permission
- `404`: request not found

**Example:**
```bash
curl -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/users/merchant-requests/550e8400-e29b-41d4-a716-446655440000"
```

### Accept merchant request

`POST /api/users/merchant-requests/{id}/accept`: accepts the request, the merchant account becomes `ACTIVE` and can log in.

**Responses:**
- `200`: updated request
- `401` / `403`: no token / `VALIDATE_MERCHANTS` permission missing
- `404`: unknown request (`MERCHANT_REQUEST_NOT_FOUND`)
- `409`: request already decided (`MERCHANT_REQUEST_ALREADY_DECIDED`) or decided concurrently (`CONCURRENT_UPDATE`)

### Reject merchant request

`POST /api/users/merchant-requests/{id}/reject` with `{ "refusalReason": "..." }` (required, 1–255 characters): refuses the request, the account stays `PENDING` and the reason is shown to the merchant at login.

**Responses:**
- `200`: updated request
- `400`: reason missing or too long (`VALIDATION_ERROR`)
- `401` / `403`: no token / `VALIDATE_MERCHANTS` permission missing
- `404`: unknown request (`MERCHANT_REQUEST_NOT_FOUND`)
- `409`: request already decided (`MERCHANT_REQUEST_ALREADY_DECIDED`) or decided concurrently (`CONCURRENT_UPDATE`)

## First association account initialization

On first startup, the service automatically creates the association admin account if the following environment variables are provided:

- `ASSOCIATION_ADMIN_EMAIL`: email of the association admin
- `ASSOCIATION_ADMIN_PASSWORD`: password (minimum 12 characters required)

**Important:** These variables must never be committed. Set them in your local `.env` file or via your deployment platform. See [shoploc-infra documentation](https://github.com/shoploc-athena/shoploc-infra) for setup instructions.

Example:
```bash
export ASSOCIATION_ADMIN_EMAIL="admin@association.local"
export ASSOCIATION_ADMIN_PASSWORD="SecurePassphrase123!"
./mvnw spring-boot:run
```

The account is created once and never modified on subsequent startups: a restart does not reset its password nor its
`password_change_required` flag. If the credentials are absent or the password is too short, no account is created
and the service starts normally.

`ASSOCIATION_ADMIN_PASSWORD` is only valid for the first login: the account must change it right away (see
[Password change required at first login](#password-change-required-at-first-login)). After that, changing the
variable has no effect on the account.

## Demo data

The Spring profile `demo` loads fictitious accounts for the city of the instance (`CITY`), through the
repeatable Flyway migrations of `src/main/resources/db/demo/<city>/`. It is enabled only by
`docker-compose.demo.yml` in `shoploc-infra`, never in production.

| City | Accounts |
|---|---|
| `lille` | 1 customer, 3 merchants (one per demo store of `store-service`) |
| `paris` | 1 customer, 1 merchant |

- The emails end with `@shoploc.example`, and every account is `ACTIVE` with a verified email. The
  accounts and their password are listed in `shoploc-infra/doc/DEMO.md`.
- The ids are fixed and shared with `store-service`: a merchant's id is the `ownerId` of their store.
- Restarting, or replaying a changed file, never creates a duplicate (`ON CONFLICT DO NOTHING`).
  Existing rows are not updated: reset with `docker compose down -v`.
- A file only accepts its own city: loading the Lille data in another city stops the migration.

To run it without Docker, start the service as in [Run locally](#run-locally), with the usual
database and the variables described above (`JWT_SECRET`, `CITY`), and add the profile:

```bash
SPRING_PROFILES_ACTIVE=demo CITY=lille JWT_SECRET=<at-least-32-bytes> ./mvnw spring-boot:run
```

## Branching and commits

- `main`: release branch only.
- `develop`: integration branch (default).
- `feature/GLOP-xx-short-description`: one branch per Jira ticket.
- Commit messages follow Conventional Commits and include the ticket, for example `feat(user): add health check [GLOP-12]`.

All changes go through a pull request with one approval.

## Part of ShopLoc

This repository is one microservice of the ShopLoc platform, under the `shoploc-athena` organization.
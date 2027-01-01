# order-service

Orders and payments service of the ShopLoc platform.

## Documentation

The architecture documentation of ShopLoc is shared by all services, in [shoploc-infra/doc](https://github.com/shoploc-athena/shoploc-infra/tree/develop/doc): architecture, decisions (ADR), code architecture, data, communication between services, run guide. [doc/README.md](doc/README.md) links to each document and lists the sections about `order-service`.

## Status

- Database schema (Flyway, GLOP-89).
- Order creation from the cart: `POST /api/orders` (GLOP-98).
- Cart management: `GET /api/cart`, `POST /api/cart/items`, `PUT` and `DELETE /api/cart/items/{articleId}` (GLOP-174).

## Tech stack

- Java 21
- Spring Boot (Web, Actuator, Security with JWT, Validation, Data JPA)
- springdoc-openapi (contract at `/v3/api-docs`, Swagger UI at `/swagger-ui.html`)
- Maven (wrapper included)
- PostgreSQL 16 (for database)
- Flyway (database migrations)
- Testcontainers (a throwaway PostgreSQL for the tests)

## Database Schema

The order-service uses Flyway migrations to manage the database schema. See the ShopLoc data model documentation in the `shoploc-infra` repository for complete schema design.

**Core tables** (Flyway migration `V1__create_order_tables.sql`):
- `cart`: Customer shopping baskets (1 per customer)
- `cart_item`: Items in cart (cascading delete)
- `order_checkout`: Checkout sessions (one per `POST /api/orders`, grouping one order per store)
- `customer_order`: Main order records with payment and status tracking
- `order_line`: Individual items within orders (no cascade delete)
- `order_status_history`: Audit trail of all state changes (no cascade delete)

**Key features**:
- Multi-city isolation: one instance and one database per city; the JWT `city` claim must match `CITY`
- First login: a restricted token (claim `pwd_change_required: true`, issued by user-service) gets `403 PASSWORD_CHANGE_REQUIRED` on every route
- Order status enum validation (CONFIRMED, PREPARING, READY, COLLECTED, CANCELLED, EXPIRED)
- Payment tracking (modes: ON_SITE, ONLINE, WALLET; statuses: TO_PAY, IN_PROGRESS, PAID, FAILED, REFUND_DUE, REFUNDED)
- Idempotency prepared in the schema only: unique (customer_id, idempotency_key) when the key is set.
  The API does not use it yet (GLOP-108), so the column stays empty
- Loose coupling (no foreign keys to user-service or store-service)

## Architecture (layered)

The code follows a layered architecture, as described in the Dossier d'Architecture Technique (GLOP-171).
Calls go one way only, controller → service → repository / client, which `LayeredArchitectureTest`
(ArchUnit) checks on every build.

```text
com.shoploc.order
├── controller   REST controllers: read the token, validate the request DTO, call one service
├── dto          request/response bodies (validated with Jakarta Validation)
├── service      use cases and business rules (totals computed here, never sent by the client)
├── repository   Spring Data JPA repositories on the Flyway tables
├── entity       JPA entities and their enums
├── client       HTTP client to store-service (stores, prices, stock reservation)
├── exception    business errors and their ProblemDetail mapping
├── security     JSON answers for 401 and 403, refusal of the restricted token (pwd_change_required)
└── config       Spring configuration: security, OpenAPI, settings, RestClient
```

Rules:

- A controller never calls a repository: it always goes through a service.
- `@Transactional` is put on the service layer only. No transaction is open during a call to store-service:
  the database writes are in `CartPersistenceService` and `OrderPersistenceService`, separate beans because
  Spring only applies `@Transactional` to calls coming from another bean.
- Dependencies are injected through the constructor (no `@Autowired` on fields, checked by ArchUnit).

## Create an order

`POST /api/orders` (role `CUSTOMER`) turns the cart of the authenticated customer into one order per store.
The customer is the `sub` of the token; prices and totals are read from store-service, never from the request.

```json
{
  "slots": [
    { "storeId": "…", "pickupSlotStart": "2026-12-18T10:00:00Z", "pickupSlotEnd": "2026-12-18T10:30:00Z" }
  ],
  "paymentMode": "ON_SITE"
}
```

Errors are `application/problem+json` with a `code`: 400 (`VALIDATION_ERROR`, `INVALID_BODY`, `EMPTY_CART`,
`INVALID_PICKUP_SLOT`), 401, 403, 404 (`STORE_NOT_FOUND`), 409 (`ARTICLES_UNAVAILABLE`, `INSUFFICIENT_STOCK`,
with `articleIds`; `CART_MODIFIED` when the cart changed during the order), 422 (`PAYMENT_MODE_NOT_ALLOWED`:
only `ON_SITE` is accepted until online payment is integrated),
503 (`STORE_SERVICE_UNAVAILABLE`).

Stock reservation: for each order, order-service makes one call to the internal API of store-service
(`POST /internal/stock-reservations`, header `X-Internal-Api-Key`). store-service reserves all the products of
the order or none of them, and lists every article that is short. Services have no stock and are not sent.
If a later reservation, the save or the cart clear fails, the stock already reserved is released
(`POST /internal/stock-reservations/{orderId}/release`).

Known limits:

- The release is tried once. If it fails, the stock stays reserved without an order and a warning with the order
  id is logged. The durable retry comes with GLOP-99.
- After a timeout, the release can answer 404 before the delayed reservation reaches store-service. That
  reservation then stays without an order. To be covered with GLOP-99.
- `POST /api/orders` has no idempotency key yet (GLOP-108): the column exists in the database but stays empty.

## Cart

The cart belongs to the customer of the token (role `CUSTOMER`). Every call returns the whole cart, with the
current names and prices read from store-service (`totalCents` only counts the `available` lines).

| Method and path | Body | Effect |
|---|---|---|
| `GET /api/cart` | | Read the cart (empty if nothing was added) |
| `POST /api/cart/items` | `{"storeId":"…","articleId":"…","quantity":1}` | Add an article (quantities are summed) |
| `PUT /api/cart/items/{articleId}` | `{"quantity":2}` | Change the quantity |
| `DELETE /api/cart/items/{articleId}` | | Remove the article (no error if it is not there) |

Rules: the cart can hold articles of several stores (the order makes one order per store), quantity from
1 to 99, the article must be published in the given store and in stock. The price is never sent by the client.

Errors: 400 (`VALIDATION_ERROR`, `INVALID_BODY`, `INVALID_PARAMETER`, `INVALID_QUANTITY`), 401, 403,
404 (`CART_ITEM_NOT_FOUND`), 409 (`ARTICLES_UNAVAILABLE`, `INSUFFICIENT_STOCK`,
`CART_MODIFIED`), 503 (`STORE_SERVICE_UNAVAILABLE`).

Concurrency: the cart has a version (optimistic locking). A change based on an old version is refused with
`409 CART_MODIFIED`; the client reads the cart again and retries. The order creation empties the cart only
if it is still the ordered version, so an article added during the order is never lost.

Known limits: the exact stock is only checked when the order reserves it; when `CART_MODIFIED` happens
after the reservation, the reserved stock is released (see Create an order).
Out of scope for the MVP: cart merge, cart expiry.

## Configuration

All values come from environment variables. Never commit real values.

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `CITY` | yes | – | City of this instance (`lille`, `paris`); tokens of another city are refused |
| `JWT_SECRET` | yes | – | Secret shared with user-service and store-service (at least 32 bytes) |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | no | local PostgreSQL | Database of the city |
| `STORE_SERVICE_URL` | yes | – | store-service of the same city (docker-compose: `http://store-service-lille:8080`) |
| `INTERNAL_API_KEY` | yes | – | Key of the `/internal/**` routes of store-service, same value as store-service (at least 32 bytes) |
| `ORDERS_MIN_LEAD_MINUTES` | no | `30` | Shortest delay between now and the start of a pickup slot |

The service refuses to start if `CITY`, `JWT_SECRET`, `STORE_SERVICE_URL` or `INTERNAL_API_KEY` is missing,
or if a secret is shorter than 32 bytes. The tests use the fake values of
`src/test/resources/application-test.properties`.

## Prerequisites

- JDK 21
- Git
- Docker (the integration tests start PostgreSQL with Testcontainers)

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

The PostgreSQL container is started once per test run and shared by all the tests. The Flyway migrations are applied to it, so the tests check the real schema and constraints. The first run downloads the PostgreSQL image and may take a minute or two.

### Interservice contracts (GLOP-194)

```bash
./mvnw -B -Dtest=StoreServiceClientTest,StoreServiceContractTest test
```

These focused tests need no Docker. `StoreServiceClientTest` checks HTTP methods, paths, request bodies,
pagination, authentication headers, business errors and network failures. `StoreServiceContractTest`
replays responses generated by store-service's real controllers and compares the consumed OpenAPI
schemas with `src/test/resources/contracts/store-service.json`.

To test a new provider version, generate its export with
`./mvnw -B -Dtest=OrderServiceContractTest test` in store-service, then run:

```bash
./mvnw -B -Dtest=StoreServiceClientTest,StoreServiceContractTest \
  -DstoreServiceContract=/absolute/path/to/store-service/target/contracts/store-service.json test
```

On Windows use `mvnw.cmd` and a Windows path. A supplied file must exist; there is no fallback if it
cannot be read. Without this option the focused local tests use the checked-in baseline.

The separate CI `contracts` job checks out store-service `develop` and regenerates the export, so CI
does not rely only on frozen mock responses. Image publication waits for both `build` and `contracts`.
Missing methods, paths, consumed fields or response codes,
changed field types, newly required inputs and changed authentication fail the check. Unused response
fields and optional query parameters may be added. Validation, conflict and release errors are replayed
through the real client. This is a focused consumed-contract check, not a full OpenAPI diff of every API.

Update the baseline only after reviewing a deliberate
contract change with both services; generate it from the provider test, never edit it by hand.

## Run locally

```bash
CITY=lille JWT_SECRET=<the shared secret> INTERNAL_API_KEY=<the internal key> \
STORE_SERVICE_URL=http://localhost:8080 SERVER_PORT=8082 ./mvnw spring-boot:run
```

The service listens on port 8080 by default; here `SERVER_PORT=8082` leaves 8080 to store-service (same ports
as in docker-compose). Check that it is up:

```bash
curl http://localhost:8082/actuator/health
```

Expected response: `{"status":"UP"}`

## Branching and commits

- `main`: release branch only.
- `develop`: integration branch (default).
- `feature/GLOP-xx-short-description`: one branch per Jira ticket.
- Commit messages follow Conventional Commits and include the ticket, for example `feat(order): add health check [GLOP-12]`.

All changes go through a pull request with one approval.

## Part of ShopLoc

This repository is one microservice of the ShopLoc platform, under the `shoploc-athena` organization.
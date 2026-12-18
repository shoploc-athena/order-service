# order-service

Orders and payments service of the ShopLoc platform.

## Documentation

The architecture documentation of ShopLoc is shared by all services, in [shoploc-infra/doc](https://github.com/shoploc-athena/shoploc-infra/tree/develop/doc): architecture, decisions (ADR), code architecture, data, communication between services, run guide. [doc/README.md](doc/README.md) links to each document and lists the sections about `order-service`.

## Status

Core database schema implemented via Flyway migration with comprehensive test coverage (18 tests). Integration with Spring Boot REST API in progress.

## Tech stack

- Java 21
- Spring Boot (Web, Actuator)
- Maven (wrapper included)
- PostgreSQL 16 (for database)
- Flyway (database migrations)
- Testcontainers (a throwaway PostgreSQL for the tests)

## Database Schema

The order-service uses Flyway migrations to manage the database schema. See the ShopLoc data model documentation in the `shoploc-infra` repository for complete schema design.

**Core tables** (Flyway migration `V1__create_order_tables.sql`):
- `cart`: Customer shopping baskets (1 per customer)
- `cart_item`: Items in cart (cascading delete)
- `order_checkout`: Checkout sessions with idempotency keys
- `customer_order`: Main order records with payment and status tracking
- `order_line`: Individual items within orders (no cascade delete)
- `order_status_history`: Audit trail of all state changes (no cascade delete)

**Key features**:
- Multi-city support via store_id references (application-enforced isolation)
- Order status enum validation (CONFIRMED, PREPARING, READY, COLLECTED, CANCELLED, EXPIRED)
- Payment tracking (modes: ON_SITE, ONLINE, WALLET; statuses: TO_PAY, IN_PROGRESS, PAID, FAILED, REFUND_DUE, REFUNDED)
- Idempotency support via unique (customer_id, idempotency_key) constraint
- Loose coupling (no foreign keys to user-service or store-service)

## Prerequisites

- JDK 21
- Git
- Docker (to run the tests)

## Line endings (Windows)

The `.gitattributes` file fixes the line endings: `mvnw` always uses LF and `*.cmd` files always use CRLF. Without it, Git on Windows (`core.autocrlf=true`) reports `mvnw.cmd` as modified right after the clone, although its content is the same.

If `git status` still shows `mvnw` or `mvnw.cmd` as modified after you pull a branch that contains `.gitattributes`:

1. Look at the change before touching anything: `git diff mvnw mvnw.cmd`. If you really edited a wrapper, keep your change and stop here. If you already staged something, check it with `git diff --cached mvnw mvnw.cmd` or stash it first.
2. If the diff only shows line endings (lines identical, only `^M` differs), restore the files from Git:

```bash
git restore mvnw mvnw.cmd
git status
```

3. Only if `git ls-files --eol mvnw mvnw.cmd` shows `i/crlf` (the index itself holds CRLF), renormalize these two files and commit the result in a dedicated commit:

```bash
git add --renormalize mvnw mvnw.cmd
```

Do not use `git add --renormalize .`: it stages every tracked change, including work you did not want in the commit.

## Running the tests

The tests run against a real, throwaway PostgreSQL (same engine as in production, `postgres:16-alpine`), started automatically with Testcontainers. No database from `docker-compose` is needed, and no in-memory database is used.

**Docker must be running** before you start the tests.

```bash
./mvnw -B verify
```

The PostgreSQL container is started once per test run and shared by all the tests. The Flyway migrations are applied to it, so the tests check the real schema and constraints. The first run downloads the PostgreSQL image and may take a minute or two.

## Run locally

```bash
./mvnw spring-boot:run
```

The service listens on port 8080 by default. Check that it is up:

```bash
curl http://localhost:8080/actuator/health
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
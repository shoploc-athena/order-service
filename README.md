# order-service

Orders and payments service of the ShopLoc platform.

## Status

Skeleton only: the Spring Boot project builds and exposes the Actuator health endpoint. Business features will be added in later iterations.

## Tech stack

- Java 21
- Spring Boot (Web, Actuator)
- Maven (wrapper included)
- PostgreSQL 16 (for database)
- Flyway (database migrations)

## Database Schema

The order-service uses Flyway migrations to manage the database schema. See [data model documentation](../shoploc-infra/docs/data-model.md) for complete schema design.

**Core tables** (Flyway migration `V1__create_order_tables.sql`):
- `cart`: Customer shopping baskets (1 per customer)
- `cart_item`: Items in cart (cascading delete)
- `order_checkout`: Checkout sessions with idempotency keys
- `customer_order`: Main order records with payment and status tracking
- `order_line`: Individual items within orders (no cascade delete)
- `order_status_history`: Audit trail of all state changes (no cascade delete)

**Key features**:
- Multi-city data isolation (city column on all tables)
- State machine enforcement via CHECK constraints (CONFIRMED → PREPARING → READY → COLLECTED)
- Payment tracking (modes: ON_SITE, ONLINE, WALLET; statuses: TO_PAY, IN_PROGRESS, PAID, FAILED, REFUND_DUE, REFUNDED)
- Idempotency support (prevents duplicate orders)
- Loose coupling (no foreign keys to user-service or store-service)

## Prerequisites

- JDK 21
- Git

## Build and test

```bash
./mvnw -B verify
```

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

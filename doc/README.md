# Documentation

The architecture documentation of ShopLoc is shared by all services. It lives in the infrastructure repository, in [shoploc-infra/doc](https://github.com/shoploc-athena/shoploc-infra/tree/develop/doc). This page lists its documents and the sections about `order-service`.

`order-service` has the cart and order API, checks the JWT locally and calls `store-service` for the prices and the stock reservation. Its known limits are listed in COMMUNICATION.md, section 7.

| Document | Content | Sections about `order-service` |
|---|---|---|
| [ARCHITECTURE.md](https://github.com/shoploc-athena/shoploc-infra/blob/develop/doc/ARCHITECTURE.md) | Services and their responsibilities, gateway, cities | 2 (state of the service), 7 (known limits) |
| [CODE_ARCHITECTURE.md](https://github.com/shoploc-athena/shoploc-infra/blob/develop/doc/CODE_ARCHITECTURE.md) | Organisation of the code of each component | 4 (layers and package diagram), 6 (choices) |
| [DATA.md](https://github.com/shoploc-athena/shoploc-infra/blob/develop/doc/DATA.md) | Databases, schemas, migrations | 6 (`order_<city>` database: carts, checkouts, orders, lines, status history) |
| [COMMUNICATION.md](https://github.com/shoploc-athena/shoploc-infra/blob/develop/doc/COMMUNICATION.md) | API contracts, errors, internal API, resilience | 2 (JWT check), 3 (order and cart API), 5 (checkout sequence, call to the internal API of `store-service`), 6 (timeout, compensation), 7 (known limits) |
| [ADR.md](https://github.com/shoploc-athena/shoploc-infra/blob/develop/doc/ADR.md) | Architecture decisions | ADR-07 (JWT checked locally), ADR-08 (synchronous REST), ADR-09 (internal key), ADR-10 (layers; hexagonal architecture considered, then set aside), ADR-15 (timeout and compensation) |
| [RUN.md](https://github.com/shoploc-athena/shoploc-infra/blob/develop/doc/RUN.md) | Start, check and test the platform | 6 (what does not work yet), 8 (run the tests) |

The reasons behind the choices made before 18 October 2026 are in the course architecture file, [Dossier_Architecture_Technique_R2.pdf](https://github.com/shoploc-athena/shoploc-infra/blob/develop/doc/Dossier_Architecture_Technique_R2.pdf) (in French).

How to build, test and run this service is described in the [README](../README.md) of this repository.

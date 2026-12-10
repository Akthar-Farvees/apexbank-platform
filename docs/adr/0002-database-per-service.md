# ADR-0002: One database per service on Amazon RDS for PostgreSQL

- **Status:** Proposed
- **Date:** 2026-12-10

## Context

The monolith uses one database. Its connection pool is exhausted during spikes, and any slow feature can starve payments. Money movements need ACID transactions and zero data loss within a region (RPO 0).

## Decision Drivers

- Each service owns its data and can change its schema alone
- A busy service must not exhaust another service's connections
- RPO 0 inside the region, and double-entry transactions
- Student budget

## Considered Options

1. **A database and database user per service, on one RDS instance**
2. **A separate RDS instance per service**
3. **One shared schema** used by all services

| | Per-service database, shared instance | Instance per service | Shared schema |
|---|---|---|---|
| Ownership boundary | Enforced by credentials | Enforced by infrastructure | Convention only |
| Failure and load isolation | Shared CPU, storage and connection limit | Full | None |
| Cross-service queries | Not possible, use APIs | Not possible, use APIs | Easy, creates coupling |
| Cost and operations | One instance | Five instances | One instance |

## Decision Outcome

Chosen: **option 1**, with option 2 as the documented production path, starting with payment-service. Each service has its own database user that cannot connect to the other databases. Schemas are managed by Flyway. No shared tables and no cross-database queries.

## Consequences

- Data from another service is read through its API, so there are no cross-service joins or transactions. Consistency between services is handled in the application (see [ADR-0003](0003-communication-sync-then-async.md)).
- The ledger, balances and idempotency record stay in one database, so a payment is a single local transaction.
- One instance is still a shared failure domain and a shared connection limit.
- **Only the production profile (Multi-AZ, synchronous standby) meets RPO 0.** The student profile (single-AZ) does not.
- **Known risk: database connections.** Maximum tasks × Hikari pool size must stay below the RDS `max_connections`. Thirty payment tasks with 10 connections each would open 300, more than small instance classes allow, and all services share the instance. Mitigation: small pools with virtual threads (waiting requests are cheap, though the pool still limits concurrent queries), and RDS Proxy in the production profile. Verify in the load test.

# ApexBank Micro-Lending & Instant Payment Platform

Cloud Computing mini project — The Open University of Sri Lanka (OUSL), Department of Electrical and Computer Engineering.

ApexBank's legacy monolithic Java micro-lending and peer-to-peer (P2P) payment engine suffers thread exhaustion and connection-pool timeouts when traffic spikes by 3,000% (salary payouts, festivals). This repository refactors it into containerized Spring Boot microservices, deployed on AWS (Amazon ECS on AWS Fargate) in later phases.

Targets: zero data loss (RPO = 0 within a region), 99.99% availability, sub-second payment latency, encrypted secret management, and static security scanning before production.

> Agents and contributors: read [`AGENTS.md`](AGENTS.md) and [`docs/plan.md`](docs/plan.md) first.

## Architecture summary

| Service | Port | Database | Owns |
|---|---|---|---|
| api-gateway | 8080 | — | Routing, JWT check, rate limits, correlation IDs |
| identity-service | 8081 | `identity_db` | Users, credentials, roles, JWT issuing, JWKS |
| customer-service | 8082 | `customer_db` | Customer profile, KYC status |
| loan-service | 8083 | `loan_db` | Loan applications, scoring, decisions |
| payment-service | 8084 | `payment_db` | Wallets, double-entry ledger, transfers, disbursements, idempotency |
| notification-service | 8085 | `notification_db` | Notifications, append-only audit trail |

Each service owns its database; data from other services is obtained only through their APIs. Only the gateway port (8080) is published locally.

## Prerequisites

- JDK 21
- Docker (with Docker Compose)
- Node.js (for Newman, the Postman CLI runner)

## Local commands

> Status: the build and services below are **available after Phase 1**. Until then, only the repository scaffolding exists.

```bash
./scripts/gen-jwt-keys.sh                       # once: creates deploy/local/secrets/*.pem
cp deploy/local/.env.example deploy/local/.env  # once: then fill in local-only values
./mvnw -B verify                                # build + all tests
docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env up -d --build
./scripts/golden-path.sh                        # Newman E2E against http://localhost:8080
./scripts/check-ledger.sh                       # every ledger transaction balances
docker compose -f deploy/local/docker-compose.yml down -v
```

## Shared `common` module

A servlet service that depends on `common` gets, through auto-configuration: Problem Details errors, `X-Correlation-Id` handling, JWT issuer/audience/expiry checks, rejection of service tokens on `/api/v1/**`, and a deny-by-default filter chain. A service that declares its own `SecurityFilterChain` must call `ResourceServerSecurity.apply(http)` on it. The gateway does not use `common`.

| Property | Default | Notes |
|---|---|---|
| `apexbank.security.jwt.issuer` | `apexbank-identity` | |
| `apexbank.security.jwt.audience` | `apexbank-api` | |
| `apexbank.service-token.client-id` | none | Setting it enables the service-token client |
| `apexbank.service-token.client-secret` | none | Secret; supply from the environment |
| `apexbank.service-token.identity-base-url` | `http://localhost:8081` | |
| `apexbank.service-token.refresh-margin` | `30s` | Refresh this long before expiry |

## Security

No secrets are committed. Local secrets live only in the git-ignored `deploy/local/.env` and `deploy/local/secrets/`. Secret scanning runs via Gitleaks (`pre-commit install` to enable the hook).

## Documentation

- [`AGENTS.md`](AGENTS.md) — rules for contributors and AI agents
- [`docs/plan.md`](docs/plan.md) — phase-by-phase plan
- `docs/adr/`, `contracts/openapi/` — added in Phase 0

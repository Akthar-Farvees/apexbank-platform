# AGENTS.md — ApexBank Micro-Lending & Instant Payment Platform

> This file is the single source of truth for any AI coding agent (and human) working in this repository.
> Read it fully before every task. If a task conflicts with this file, STOP and ask the human.
> Claude Code users: create `CLAUDE.md` at the repo root containing only the line `@AGENTS.md`.

---

## 1. Project context

**Course:** The Open University of Sri Lanka (OUSL), Department of Electrical and Computer Engineering — Cloud Computing mini project.

**Case study:** ApexBank runs a legacy monolithic Java micro-lending and peer-to-peer (P2P) payment engine on-premises. During salary payouts and festival seasons, traffic spikes by 3,000%, causing thread exhaustion, connection-pool timeouts and payment failures. We are refactoring it into containerized Spring Boot microservices deployed on **AWS** (Amazon ECS on AWS Fargate).

**Non-functional targets (regulatory):**
- Zero data loss (RPO = 0 within a region), 99.99% availability target, sub-second latency on the payment path.
- Encrypted secret management — no secrets in code, properties files, images or pipelines.
- Strict static security scanning before code reaches production.

**Marking rubric (we target "Excellent" in all):**

| # | Criterion | Weight |
|---|---|---|
| 1 | Java microservice and cloud architecture (decomposition, PaaS/containers, scaling rationale) | 25% |
| 2 | DevSecOps CI/CD (Maven, SonarQube, Trivy/OWASP, automated deploy) | 25% |
| 3 | Security, IAM and secrets management (Secrets Manager, encryption, least privilege, shared responsibility) | 20% |
| 4 | Data management and resilience (storage tiering, queues, multi-region DR, RTO/RPO) | 15% |
| 5 | FinOps and observability (auto-scaling, budgets, JVM/APM monitoring) | 15% |

The full phase-by-phase plan is in `docs/plan.md`. **Always check which phase you are in and do not build later-phase features early** (see Section 13).

---

## 2. How you (the agent) must work

1. **Read first:** this file, `docs/plan.md` (the current phase), the relevant OpenAPI contract in `contracts/openapi/`, and existing code in the module you will touch.
2. **Plan before coding:** for any task larger than a small fix, write a short plan (files to create/change, tests to add) in your first message, then execute it.
3. **One task = one branch = one pull request.** Branch names: `<type>/p<phase>-<scope>`, e.g. `feat/p1-identity-service`, `chore/p0-maven-skeleton`, `docs/p0-adrs`. The human creates the branch.
4. **Standing Git rule: the agent never runs git commands that change state** (no `add`, `commit`, `checkout`, `switch`, `branch`, `merge`, `rebase`, `reset`, `stash`, `pull`, `push`, `tag`, etc.) **and never opens or merges pull requests.** Read-only commands (`status`, `diff`, `log`, `grep`, `check-ignore`) are allowed. Instead, the agent suggests the branch name, commit message and PR description; the human runs them, reviews and merges. This overrides any task prompt that says otherwise.
5. **Commits:** suggested messages follow Conventional Commits — `feat(payment): add idempotent transfers`, `test(loan): cover scoring rules`, `chore(build): add jacoco`, `docs(adr): add ADR-0003`. Every suggested commit message must end with exactly this trailer line and no other trailer: `Authored-By: Akthar-Farvees aktharfarvees.dev@gmail.com`. Never add `Co-Authored-By`, `Claude-Session`, "Generated with Claude Code" or session links to commit messages or PR descriptions.
6. **Before you say a task is done**, run and pass:
   - `./mvnw -B verify` (all modules, includes tests and coverage checks)
   - any task-specific verification listed in the task
   - `git grep -nIiE "(password|secret|private[_-]?key|BEGIN (RSA )?PRIVATE KEY|aws_access_key_id)\s*[:=]"` must show **no real secrets** (placeholders like `${DB_PASSWORD}` are fine)
7. **Report at the end of every task:** what you built, files changed, commands you ran with results, anything skipped or uncertain, follow-ups, and the suggested branch name, commit message and PR description.
8. **Keep changes scoped.** Do not refactor unrelated modules. Do not reformat files you did not change.
9. **Ask the human (do not guess) when:** a contract must change, a new third-party dependency is not in the approved list (Section 4), a rule in this file seems wrong, or a requirement is ambiguous.
10. **Never** delete or weaken tests to make a build pass, never add `@Disabled` without a linked reason, never lower coverage thresholds.

---

## 3. Non-negotiable security rules

- **No secrets in the repository. Ever.** No passwords, keys, tokens, connection strings with credentials, PEM files or AWS credentials in code, YAML, properties, Dockerfiles, tests, scripts or docs.
  - Secrets are injected through environment variables or mounted files locally, and through **AWS Secrets Manager** in the cloud (Phase 3).
  - Use placeholders **without default values** for secrets so the app fails fast: `password: ${PAYMENT_DB_PASSWORD}`.
  - Non-secret settings may have defaults: `${CUSTOMER_SERVICE_URL:http://localhost:8082}`.
  - Local secret values live only in `deploy/local/.env` and `deploy/local/secrets/` — both are git-ignored. Commit `deploy/local/.env.example` with dummy placeholders only.
  - Service client secrets (`LOAN_SERVICE_CLIENT_SECRET`, `PAYMENT_SERVICE_CLIENT_SECRET`) have no defaults, are at most 72 bytes (BCrypt) and appear in `.env.example` only as dummy placeholders.
  - Test-only keys/passwords must be generated at test runtime (e.g., generate an RSA key pair in the test) or come from Testcontainers — never committed.
- **Never log** passwords, JWTs, Authorization headers, full NIC numbers, full phone numbers or full account/wallet numbers. Mask them (e.g., `*******123V`, `+9477****567`).
- **Authentication:** every service except identity's public endpoints is an OAuth2 resource server validating RS256 JWTs (signature via JWKS, issuer, audience, expiry). The one exception is `POST /internal/v1/service-tokens` on identity-service, authenticated with HTTP Basic. **Public `/api/v1/**` endpoints accept user tokens only:** a service token (`sub` starting `svc:`) gets `401 UNAUTHENTICATED` at the gateway and at the service. **Exception:** identity's public endpoints (register, login, JWKS) ignore the `Authorization` header entirely, so a user or service token sent there is neither used nor rejected. All other `/api/v1/**` endpoints reject service tokens with `401`.
- **Authorization:** always check resource ownership (the JWT `sub` must own the resource), except where an internal endpoint explicitly accepts a service scope (6.4, 6.5). Return `403` when an authenticated user accesses another customer's resource.
- **Passwords:** BCrypt (strength 12). Generic error on failed login (do not reveal whether the email exists). Lock the account for 15 minutes after 5 consecutive failed logins.
- **Input validation:** Bean Validation on every request DTO; reject unknown/invalid values with `400`.
- **No wildcard CORS**, no `permitAll()` on business endpoints, no disabled CSRF reasoning comments missing (CSRF can be disabled because APIs are stateless bearer-token APIs — state this in a comment).
- **Actuator:** expose only `health` and `info`; health details hidden externally.
- **Containers:** run as a non-root user; no build tools in runtime images; never use the `latest` tag.
- **Dependencies:** only from Maven Central; versions managed in the parent POM; no SNAPSHOTs.

---

## 4. Technology stack and versions

| Area | Choice |
|---|---|
| Language | Java 21 (LTS) — use records, sealed types and pattern matching where they help |
| Framework | **Spring Boot 4.1.4**, Spring Cloud **2025.1.6**, Spring Cloud AWS **4.2.2** (in the `aws` profile only: Secrets Manager in the five services with secrets, verified on Boot 4.1.4, Task 3.3 Part B; CloudWatch metrics in all six services, through `metrics/`). Exact versions are pinned as properties in the parent POM. See "Pinned versions" below. |
| Build | Maven multi-module with Maven Wrapper (`./mvnw`) |
| Web (services) | Spring Web MVC (`spring-boot-starter-webmvc`) with virtual threads |
| Gateway | Spring Cloud Gateway, reactive (WebFlux) server variant — use the artifact name that matches the chosen Spring Cloud release |
| Security | `spring-boot-starter-security`, `spring-boot-starter-security-oauth2-resource-server` (Nimbus JOSE for signing in identity-service) |
| Persistence | Spring Data JPA, PostgreSQL 16, Flyway (`spring-boot-starter-flyway` + `flyway-database-postgresql`) |
| Resilience | Resilience4j via `spring-cloud-starter-circuitbreaker-resilience4j` (retry, circuit breaker, timeouts) |
| HTTP client | Spring `RestClient` (services); `WebClient` only inside the gateway |
| API docs | springdoc-openapi (`springdoc-openapi-starter-webmvc-api`: the `/v3/api-docs` JSON only, no Swagger UI; the gateway has no springdoc, as it has no API of its own). Human-readable pages: `scripts/docs-preview.sh` (Redocly CLI, image pinned by digest) |
| Rate limiting | In-memory token bucket in the gateway (Bucket4j allowed) |
| Testing | JUnit 6 (Jupiter API), AssertJ, Mockito, Spring Boot Test, Testcontainers 2.x (PostgreSQL) with `@ServiceConnection`, WireMock for downstream HTTP, JaCoCo |
| E2E | Postman collection run with Newman |
| Containers | Docker multi-stage builds, Docker Compose for local |
| Later phases (do not add before their phase) | Spring Cloud AWS (Secrets Manager, SQS/SNS, S3), ADOT Java agent, Terraform, GitHub Actions |

### Pinned versions

| Component | Version | Managed by |
|---|---|---|
| Spring Boot | 4.1.4 (4.1.3 managed Tomcat 11.0.27, CVE-2026-118028; 4.1.4 manages 11.0.30) | parent POM property |
| Spring Cloud | 2025.1.6 (Gateway 5.0.6, CircuitBreaker 5.0.3, Resilience4j 2.3.0) | parent POM property |
| Spring Cloud AWS | 4.2.2 | parent POM property |
| Testcontainers | 2.0.5 | parent POM property |
| springdoc-openapi | 3.3.0 (built on Boot 4.2.0; we run it on Boot 4.1) | parent POM property |
| Bucket4j (`bucket4j_jdk17-core`) | 8.23.0 | parent POM property |
| WireMock (`wiremock-standalone`) | 3.13.3 | parent POM property |
| JaCoCo | 0.8.16 | parent POM property |
| Kotlin (`kotlin-stdlib`, via resilience4j) | 2.5.0, overriding Boot's 2.3.21 (CVE-2026-53914) | parent POM property, `kotlin-bom` import |
| sonar-maven-plugin (CI only) | 5.9.0.7382 | parent POM property |
| dependency-check-maven (CI only) | 13.1.0 | parent POM property |
| Maven (wrapper) | 3.10.3 (wrapper 3.3.4) | `.mvn/wrapper` |
| compiler / surefire / failsafe plugins | 3.16.0 / 3.7.0 / 3.7.0 | parent POM property |

### Spring Boot 4 changes to follow

- **Modular starters:** use `spring-boot-starter-webmvc` (not `spring-boot-starter-web`), `spring-boot-starter-security-oauth2-resource-server`, `spring-boot-starter-flyway`, `spring-boot-starter-restclient`, and the matching test starters (e.g. `spring-boot-starter-webmvc-test`, `spring-boot-starter-security-test`, `spring-boot-starter-data-jpa-test`).
- **Jackson 3:** packages are `tools.jackson.*` (annotations stay in `com.fasterxml.jackson.annotation`).
- **Testcontainers 2.x:** artifacts are prefixed, e.g. `testcontainers-postgresql`, `testcontainers-junit-jupiter`.
- **JUnit 6:** managed by the Boot BOM.

> **Support window:** Spring Boot 4.1 OSS support ends **2027-07-31**. The project is assumed to end before mid-2027.
>
> **Why not 4.2 (decided 2026-12-14):** Spring Cloud AWS has no GA release for Boot 4.2 (only 4.3.0-M1), and Phase 3 needs it for Secrets Manager.
>
> **Spring Cloud AWS on 4.1:** its compatibility table lists 4.2.2 for Boot 4.0.x only. A scratch check on 2026-12-14 (not committed) added `spring-cloud-aws-starter-secrets-manager` 4.2.2 to identity-service on Boot 4.1.3: it compiled, the context started and the module's tests passed with the import disabled for tests, and with it enabled a property was loaded from a local Secrets Manager stub. Nothing was tested against real AWS.
>
> **Phase 3 re-check:** before adding Spring Cloud AWS, check its compatibility table and releases again. In the cloud profile, do not mark the secret import `optional:`, so a service without its secret fails to start.

**Approved extra libraries:** Bucket4j, WireMock, Testcontainers, springdoc-openapi, Resilience4j, Micrometer (comes with Actuator). Anything else needs human approval.
**Do not use:** Lombok (use records/plain Java), field injection (`@Autowired` on fields), Spring Cloud Netflix (Eureka/Zuul/Hystrix), H2 for integration tests (use Testcontainers PostgreSQL).

---

## 5. Repository layout

```
apexbank-platform/
├── AGENTS.md                      # this file
├── CLAUDE.md                      # contains only: @AGENTS.md  (for Claude Code)
├── README.md                      # how to build, run, test
├── pom.xml                        # parent POM (packaging pom)
├── mvnw, mvnw.cmd, .mvn/          # Maven Wrapper
├── common/                        # shared, framework-light library (see 7.1)
├── metrics/                       # CloudWatch metrics for all six services, aws profile only (see 7.8)
├── services/
│   ├── api-gateway/
│   ├── identity-service/
│   ├── customer-service/
│   ├── loan-service/
│   ├── payment-service/
│   └── notification-service/
├── contracts/
│   └── openapi/                   # identity.yaml, customer.yaml, loan.yaml, payment.yaml, notification.yaml
├── deploy/
│   └── local/
│       ├── docker-compose.yml
│       ├── .env.example           # committed, dummy values only
│       ├── .env                   # git-ignored, real local values
│       ├── secrets/               # git-ignored (JWT PEM files)
│       └── postgres/init/01-create-databases.sh
├── tests/
│   └── e2e/
│       ├── golden-path.postman_collection.json
│       └── local.postman_environment.json
├── scripts/
│   ├── gen-jwt-keys.sh            # creates deploy/local/secrets/jwt-private.pem and jwt-public.pem
│   ├── build-images.sh            # packages the jars with Maven, then builds the six Docker images from them
│   ├── golden-path.sh             # runs Newman against the local gateway
│   ├── docs-preview.sh            # renders contracts/openapi/ into docs-preview/ (git-ignored)
│   └── check-ledger.sh            # SQL check that every ledger transaction balances
├── docs/
│   ├── plan.md                    # phase-wise implementation plan (exported from the planning doc)
│   ├── architecture.md
│   ├── adr/                       # 0001-*.md ... (MADR format)
│   └── evidence/phase-0 ... phase-7/
├── infra/                         # Terraform — Phase 3 only, do not create earlier
└── .github/
    ├── pull_request_template.md
    └── workflows/                 # Phase 2 only, do not create earlier
```

Each service module follows the same internal layout:

```
services/<name>/
├── pom.xml
├── Dockerfile
└── src/
    ├── main/java/lk/apexbank/<name>/
    │   ├── <Name>Application.java
    │   ├── api/            # controllers, request/response DTOs (records), exception mapping
    │   ├── domain/         # entities, value objects, domain services, business rules
    │   ├── persistence/    # Spring Data repositories
    │   ├── client/         # outbound HTTP clients to other services (interfaces + RestClient impls)
    │   ├── config/         # @Configuration, @ConfigurationProperties
    │   └── security/       # security config, ownership checks
    ├── main/resources/
    │   ├── application.yml
    │   ├── application-local.yml
    │   └── db/migration/V1__init.sql ...
    └── test/java/lk/apexbank/<name>/...
```

Base package: `lk.apexbank.<service>` with the `-service` suffix dropped: `lk.apexbank.identity`, `lk.apexbank.customer`, `lk.apexbank.loan`, `lk.apexbank.payment`, `lk.apexbank.notification`, `lk.apexbank.gateway`, `lk.apexbank.common`.

---

## 6. Service catalog

| Service | Port | Database | Owns | Called by |
|---|---|---|---|---|
| api-gateway | 8080 | — | Routing, JWT check, rate limits, correlation IDs | Clients |
| identity-service | 8081 | `identity_db` | Users, credentials, roles, JWT issuing, JWKS | Gateway |
| customer-service | 8082 | `customer_db` | Customer profile, KYC status | Gateway, loan-service |
| loan-service | 8083 | `loan_db` | Loan applications, scoring, decisions | Gateway |
| payment-service | 8084 | `payment_db` | Wallets, double-entry ledger, transfers, disbursements, idempotency | Gateway, loan-service |
| notification-service | 8085 | `notification_db` | Notifications, append-only audit trail | Gateway, loan-service, payment-service |

**Data ownership rule:** a service reads/writes only its own database. Data from another service is obtained only through that service's API (later: events). No shared tables, no cross-database queries.

**Identity rule:** `customerId` == the user's `userId` (UUID) == JWT `sub`. One user is one customer.

### 6.1 identity-service
Public endpoints (routed by gateway without JWT):
- `POST /api/v1/auth/register` — body `{email, password, fullName}` → `201 {userId}`. Email unique (stored lowercase). Password ≥ 10 chars with upper, lower and digit, at most 72 characters **and** at most 72 bytes in UTF-8 (BCrypt limit).
- `POST /api/v1/auth/login` — body `{email, password}` → `200 {accessToken, tokenType:"Bearer", expiresIn}`. Lockout after 5 failures for 15 min. A locked account gets `401 AUTH_FAILED`, identical to a wrong password; log the lock reason internally only.
- `GET /.well-known/jwks.json` — public JWK set (RSA public key with `kid`).

Internal endpoint (not routed by the gateway):
- `POST /internal/v1/service-tokens` — HTTP Basic (`clientId`, `clientSecret`), no body → `200 {accessToken, tokenType:"Bearer", expiresIn}`. JWT claims `iss=apexbank-identity`, `aud=apexbank-api`, `sub=svc:<clientId>`, `scope` (array), `iat`, `exp` (5 min), `jti`; same `kid` and keys as user tokens. Wrong credentials → `401 AUTH_FAILED`.
- Registered at startup from env vars: `loan-service` (`payments:disburse`, `notifications:send`), `payment-service` (`notifications:send`). Only BCrypt hashes are kept (memory or DB); secrets are compared with BCrypt (also run a dummy comparison for unknown clients). Never log client secrets or Basic headers.

JWT format: RS256, header `kid`; claims `iss=apexbank-identity`, `aud=apexbank-api`, `sub=<userId>`, `roles=["CUSTOMER"]`, `iat`, `exp` (15 min, configurable), `jti`.
Keys: property `apexbank.jwt.private-key` (PEM string) takes precedence; else `apexbank.jwt.private-key-location` (e.g., `file:/run/secrets/jwt-private.pem`). Same for public key, plus `apexbank.jwt.key-id`. (Phase 3 will supply the PEM string from Secrets Manager with no code change.)

### 6.2 customer-service
- `PUT /api/v1/customers/me` — upsert profile `{fullName, phone, nic, address}`; phone `^\+94\d{9}$`; NIC `^([0-9]{9}[vVxX]|[0-9]{12})$`.
- `GET /api/v1/customers/me`
- `POST /api/v1/customers/me/kyc` — `{documentType: NIC|PASSPORT, documentNumber}`; simulated verification: a valid NIC format matching the profile NIC → `VERIFIED`, otherwise `REJECTED`. Statuses: `NOT_SUBMITTED`, `VERIFIED`, `REJECTED`. Changing the profile NIC resets KYC to `NOT_SUBMITTED` (the trailing `V`/`X` is not case-sensitive). A NIC may be `VERIFIED` on only one profile, enforced by a partial unique index on `customer(upper(nic)) WHERE kyc_status = 'VERIFIED'`; a submission for a NIC that another customer has verified returns the normal KYC response with `REJECTED`, with no hint that it exists elsewhere, and a unique violation from a race maps to `REJECTED`, never `500`. (Document upload to S3 comes in Phase 5 — define a `DocumentStore` interface now with a no-op/local implementation.)
- `GET /internal/v1/customers/{customerId}` → `{customerId, fullName, kycStatus}`; caller's JWT `sub` must equal `customerId`.

### 6.3 loan-service
- `POST /api/v1/loans` — header `Idempotency-Key` (required), body `{amount, termMonths, purpose}` → `201` with the loan (including decision and status).
- `GET /api/v1/loans/{loanId}` — owner only, else `403`.
- `GET /api/v1/loans` — caller's loans, paged.

Idempotency: the `loan` table stores `idempotency_key` and `request_hash`. Same key + same body returns the same loan; same key + different body → `422 IDEMPOTENCY_KEY_REUSED`.

Request schema: `amount` from 0.01 to 10,000,000.00 (else `400 VALIDATION_FAILED`); the 5,000–100,000 range below is a business rule.

Scoring rules (all values in `@ConfigurationProperties("apexbank.loan")`):
1. KYC must be `VERIFIED` (fetched from customer-service) → else `REJECTED` with reason `KYC_NOT_VERIFIED`.
2. `5,000.00 ≤ amount ≤ 100,000.00` LKR → else `REJECTED` with `AMOUNT_OUT_OF_RANGE`.
3. `1 ≤ termMonths ≤ 24` → else `400` validation error.
4. No other loan in status `SUBMITTED`, `APPROVED`, `DISBURSEMENT_PENDING` or `DISBURSED` → else `REJECTED` with `EXISTING_ACTIVE_LOAN`. Enforced in the database too, by a partial unique index on `loan(customer_id) WHERE status IN (` those four `)`; a violation of that index is turned into a `REJECTED` loan with `EXISTING_ACTIVE_LOAN` (saved in a new transaction), never a 500.
5. Flat interest 1.5% per month: `totalRepayable = amount × (1 + 0.015 × termMonths)`, `monthlyInstallment = totalRepayable / termMonths` (scale 2, `HALF_EVEN`).

Every failing rule is listed in `decisionReasons`, not only the first. Repayment is out of scope, so a `DISBURSED` loan stays active and each customer gets one loan in Phase 1.

KYC lookup: customer-service `404` (no profile) → `REJECTED` with `KYC_NOT_VERIFIED`. customer-service unavailable → `503 DOWNSTREAM_UNAVAILABLE` and **nothing is stored**, so the client can retry with the same `Idempotency-Key`.

A replay (same key, same body) returns the loan's **current** state, which may have moved on since the first response.

Status lifecycle: `SUBMITTED → APPROVED → DISBURSED`, or `SUBMITTED → REJECTED`, or `APPROVED → DISBURSEMENT_PENDING → DISBURSED` (retry).
Disbursement (Phase 1, synchronous): after the APPROVED decision is committed, call payment-service `POST /internal/v1/disbursements` with `Idempotency-Key: loan-<loanId>`, wrapped in Resilience4j retry + circuit breaker + 3 s timeout. Only a `201` → `DISBURSED`. Any failure → `DISBURSEMENT_PENDING`; a non-retryable 4xx (e.g. `422`) also keeps it there and logs an `ERROR` with the `errorCode` (Phase 6 alarms on it). A `@Scheduled` job runs every 30 s and retries loans in `DISBURSEMENT_PENDING`, plus loans in `APPROVED` whose `updated_at` is older than 60 seconds (safe because the `loan-<loanId>` Idempotency-Key prevents double payment). Each run keeps claiming loans, each at most once, until none can be claimed or its time budget is used up (`run-time-budget`, default 25 s), **one short transaction per loan**: claim it with `FOR UPDATE SKIP LOCKED`, call payment-service, update its status, commit. So several instances never work the same loan at once, and a row is locked only for its own call. Each run has its own correlation ID. Every disbursement call, the first inline attempt included, uses loan-service's service token (scope `payments:disburse`), cached and refreshed before expiry. The user's JWT is forwarded only on the inline customer lookup.
Publish decisions through a `LoanEventPublisher` interface; the Phase 1 implementation calls notification-service over HTTP (never delays or fails the loan). **Notifications are asynchronous:** `@Async` on a bounded executor (virtual threads with a concurrency bound and bounded queue; when full, log and drop — never run on or block the request thread). A `TaskDecorator` propagates the MDC/correlation ID. The notification call has a 2 s timeout, and failures are only logged. loan-service **always** sends notifications with its cached service token (scope `notifications:send`), refreshed before expiry; it never captures or holds the user's token for async work. Phase 5 replaces it with the transactional outbox + SNS.
In the `aws` profile, loan-service sends notifications to the SQS queue `apexbank-notifications`, and notification-service consumes it idempotently; other profiles use the direct HTTP call.

### 6.4 payment-service
- `GET /api/v1/wallets/me` — returns the caller's wallet; creates it (balance 0.00 LKR) if missing.
- `GET /api/v1/wallets/me/transactions` — paged ledger history for the caller's wallet.
- `POST /api/v1/payments` — header `Idempotency-Key` (required), body `{recipientCustomerId, amount, currency:"LKR", note}` → `201 {paymentId, status:"COMPLETED", amount, ...}`.
  - `0.01 ≤ amount ≤ 200,000.00`; cannot pay yourself (`422 SELF_TRANSFER`); recipient wallet must exist (`422 RECIPIENT_NOT_FOUND`); insufficient balance → `422 INSUFFICIENT_FUNDS`.
- `GET /api/v1/payments/{paymentId}` — sender or recipient only.
- `POST /internal/v1/disbursements` — header `Idempotency-Key`; body `{loanId, customerId, amount, currency}`; **only** a service token with scope `payments:disburse`. Any user token gets `403 FORBIDDEN`, even for its own `customerId`, so that no customer can pay themselves from the loan pool without an approved loan. For this endpoint `idempotency_record.caller_id` is the body's `customerId`, **not** the token `sub`; a unique index on `ledger_transaction(reference_id) WHERE type = 'DISBURSEMENT'` is the backstop. Debits the system loan-pool wallet, credits the customer's wallet (created if missing).

**Ledger model (double-entry, mandatory):**
- `wallet(id, customer_id UNIQUE NULL, type CUSTOMER|SYSTEM, currency, balance NUMERIC(19,2), version, created_at)`
- `ledger_transaction(id, type TRANSFER|DISBURSEMENT, reference_id, idempotency_key, note VARCHAR(140), created_at)`
- `paymentId` = `ledger_transaction.id`. **Never log the payment note.**
- `ledger_entry(id, transaction_id, wallet_id, direction DEBIT|CREDIT, amount NUMERIC(19,2), created_at)`
- Every transaction writes exactly one DEBIT and one CREDIT of the same amount **in one database transaction**, and updates both wallet balances in that same transaction. Sum of debits == sum of credits for every transaction.
- Flyway seeds one `SYSTEM` wallet "LOAN_POOL" with balance `100000000.00` LKR.
- Concurrency: **pessimistic row locks**. In the transaction that posts the entries, lock both wallets with one `SELECT ... FOR UPDATE` in ascending wallet-id order (so transfers cannot deadlock), with `lock_timeout` 2 s; a lock that cannot be had is `409 CONFLICT`, safe to retry with the same `Idempotency-Key`. `@Version` on `wallet` stays as a safety net. A balance must never go negative (also enforce with a `CHECK (balance >= 0)` constraint for customer wallets). Optimistic locking with a few retries was rejected: under parallel transfers from one wallet it refuses requests the balance could cover.
- **Phase 6 item:** the `LOAN_POOL` row is a hot lock, held by every disbursement, so a salary-day spike serializes them. Candidate fixes: sharded pool wallets, or not locking the `SYSTEM` wallet.

**Idempotency (mandatory for `POST /api/v1/payments` and `POST /internal/v1/disbursements`):**
- Table `idempotency_record(idempotency_key, caller_id, request_hash, response_status, response_body, created_at)`, unique on `(idempotency_key, caller_id)`, written in the **same transaction** as the ledger change.
- Missing header → `400 IDEMPOTENCY_KEY_REQUIRED`. Same key + same request hash → return the stored response (same `paymentId`, no second debit). Same key + different body → `422 IDEMPOTENCY_KEY_REUSED`.
- A refused payment (any 4xx) stores no idempotency record, so the same key can be used again once the cause is fixed.
- Records older than 24 h may be purged by a scheduled job.
After commit (`@TransactionalEventListener(phase = AFTER_COMMIT)` plus `@Async`), notify notification-service (`PAYMENT_SENT` to sender, `PAYMENT_RECEIVED` to recipient, `LOAN_DISBURSED` for disbursements) via a `PaymentEventPublisher` interface, using a cached service token refreshed before expiry (the sender's token could not notify the recipient); failures are logged and never roll back the payment. **Notifications are asynchronous:** `@Async` on a bounded executor (virtual threads with a concurrency bound and bounded queue; when full, log and drop — never run on or block the request thread). A `TaskDecorator` propagates the MDC/correlation ID. The notification call has a 2 s timeout, and failures are only logged.
In the `aws` profile, payment-service sends notifications to the SQS queue `apexbank-notifications`, and notification-service consumes it idempotently; other profiles use the direct HTTP call.

**One disbursement per loan:** `ledger_transaction.reference_id` = `loanId` for disbursements. After authorization, and before posting, look up an existing `DISBURSEMENT` transaction for the `loanId`. If it exists with the same `customerId`, amount and currency, return it as the same `201` response with no new posting and no new notification, whether or not the idempotency record still exists; if they differ → `422 IDEMPOTENCY_KEY_REUSED` (never reveal the other disbursement). If a concurrent insert hits the unique index, re-read in a new transaction and apply the same rule.

### 6.5 notification-service
- `POST /internal/v1/notifications` — `{customerId, type, title, message, referenceId}`; stores a notification and an audit record; "sends" by logging a masked message (simulated SMS/email channel).
- In the `aws` profile, payment-service and loan-service send notifications to the SQS queue `apexbank-notifications` and notification-service consumes it idempotently; other profiles use the direct HTTP call.
- `GET /api/v1/notifications/me` — caller's notifications, newest first, paged.
- Types: `LOAN_APPROVED`, `LOAN_REJECTED`, `LOAN_DISBURSED`, `PAYMENT_SENT`, `PAYMENT_RECEIVED`.
- `audit_record(id, event_type, customer_id, reference_id, payload JSONB, occurred_at)` is **append-only**: no update/delete endpoints, and a Flyway-created trigger that raises an error on `UPDATE` or `DELETE`.
- Write audit records through an `AuditArchive` interface (Phase 1: database; Phase 5: S3 with Object Lock).
- Internal endpoint auth: **only** a service token with scope `notifications:send`. A user token, or a service token without that scope, gets `403 FORBIDDEN`. loan-service and payment-service are the callers.

### 6.6 api-gateway
- Routes:
  - `/api/v1/auth/**`, `/.well-known/jwks.json` → identity-service. **Only** `POST /api/v1/auth/register`, `POST /api/v1/auth/login` and `GET /.well-known/jwks.json` are public; every other `/api/v1/auth/**` path requires a user token.
  - `/api/v1/customers/**` → customer-service
  - `/api/v1/loans/**` → loan-service
  - `/api/v1/payments/**`, `/api/v1/wallets/**` → payment-service
  - `/api/v1/notifications/**` → notification-service
  - `/internal/**` → **always `404`** (never routed)
- Validates JWTs (issuer, audience, signature via identity's JWKS) on every route except the three public endpoints above and `/actuator/health/**`.
- Adds `X-Correlation-Id` (UUID) if absent and forwards it downstream; returns it in the response.
- Rate limits (in-memory token bucket per instance): 20 req/s per JWT `sub` (burst 40); `POST /api/v1/auth/login` and `POST /api/v1/auth/register` 5 req/min per client IP, each with its own bucket. All limits are configurable (`GATEWAY_LOGIN_LIMIT_PER_MINUTE`, `GATEWAY_REGISTER_LIMIT_PER_MINUTE`, `GATEWAY_USER_RATE_PER_SECOND`, `GATEWAY_USER_BURST`). Exceeded → `429` with `Retry-After`.
- Downstream timeouts: connect 2 s, response 5 s. Request body limit 1 MB.
- Every `401` and `403`, including those from Spring Security's filter chain, is ProblemDetail with `errorCode` (`UNAUTHENTICATED` / `FORBIDDEN`) and `correlationId`, using a custom reactive `ServerAuthenticationEntryPoint` and `ServerAccessDeniedHandler`.
- Gateway does not depend on `common` (common is servlet-oriented).

---

## 7. Cross-cutting conventions

### 7.1 `common` module
Framework-light shared code used by the five servlet services:
- Every `401` and `403`, including those produced by Spring Security before a controller runs, is returned as ProblemDetail with `errorCode` (`UNAUTHENTICATED` / `FORBIDDEN`) and `correlationId`, using a custom `AuthenticationEntryPoint` and `AccessDeniedHandler` (servlet versions here; the gateway has its own reactive versions). Login failures remain `AUTH_FAILED`.
- `ErrorCode` enum and an `ApiException` hierarchy.
- A base `@RestControllerAdvice` producing **RFC 9457 Problem Details** (`ProblemDetail`) with extra properties `errorCode`, `correlationId`, `fieldErrors`.
- `CorrelationIdFilter` (servlet) — reads/creates `X-Correlation-Id`, puts it into the SLF4J MDC as `correlationId`, echoes it in the response, and a `ClientHttpRequestInterceptor` that forwards it (plus the `Authorization` header) on outbound `RestClient` calls.
- `Money` helpers (scale 2, `RoundingMode.HALF_EVEN`, currency `LKR`) and masking utilities for NIC/phone/IDs.
- `CurrentUser` helper to read the JWT `sub` and roles; `OwnershipGuard` for owner checks.
- Service-token client (cache, refresh before expiry) for outbound calls; the interceptor must not overwrite an `Authorization` header that is already set. Map the `scope` claim to authorities, and reject service tokens on `/api/v1/**`.
- Shared resource-server defaults (issuer/audience validators) exposed as Spring `@AutoConfiguration` so each service gets them by depending on `common`.

### 7.2 API style
- Base path `/api/v1/...` for public APIs, `/internal/v1/...` for service-to-service APIs.
- JSON, camelCase. **Unknown JSON properties in a request body are rejected** with `400 VALIDATION_FAILED` (ProblemDetail); `common` configures this for every servlet service. Responses from other services are read leniently, so adding a response field does not break callers. IDs are UUIDs. Timestamps are ISO-8601 UTC (`Instant`).
- Money: JSON number with 2 decimals; Java `BigDecimal`; DB `NUMERIC(19,2)`; currency `"LKR"` only for now. Validate amounts in Java with `BigDecimal` and `@Digits(integer = 17, fraction = 2)`, never with floating-point maths.
- Paging: `page` (0-based), `size` (default 20, max 100); response `{content, page, size, totalElements, totalPages}`.
- Status codes: `200`, `201` (+`Location`), `400` validation, `401` unauthenticated (`UNAUTHENTICATED`; failed login is `AUTH_FAILED`), `403` not owner (`FORBIDDEN`), `404` not found, `409` conflict, `413` body too large (`PAYLOAD_TOO_LARGE`), `422` business rule, `429` rate limited, `503` downstream unavailable.
- **The OpenAPI files in `contracts/openapi/` are the contract.** Implementation must match them exactly; a mismatch is a bug. Changing a contract requires human approval and updating the YAML in the same PR.

### 7.3 Configuration
- `application.yml` = defaults for all environments (no secrets). `application-local.yml` = Docker Compose / local overrides. Tests use Testcontainers, not a `test` database.
- Required settings in every servlet service:
  ```yaml
  spring:
    threads.virtual.enabled: true
    jpa.open-in-view: false
    jpa.hibernate.ddl-auto: validate
    datasource.hikari.maximum-pool-size: ${DB_POOL_SIZE:10}
  management:
    endpoints.web.exposure.include: health,info
    endpoint.health.probes.enabled: true
    endpoint.health.show-details: never
  springdoc:
    api-docs.enabled: ${SPRINGDOC_ENABLED:false}   # true only in application-local.yml
  ```
- Outbound service URLs are properties: `apexbank.clients.customer.base-url: ${CUSTOMER_SERVICE_URL:http://localhost:8082}` (same pattern for payment and notification).
- Business limits (loan amounts, interest rate, transfer limit) are `@ConfigurationProperties` with validation, never magic numbers in code.

### 7.4 Persistence
- Flyway migrations in `src/main/resources/db/migration`, named `V<n>__<description>.sql`. Never edit a merged migration — add a new one.
- Use `NUMERIC(19,2)` for money, `TIMESTAMPTZ` for time, `UUID` primary keys, explicit foreign keys and indexes, `CHECK` constraints for enums and non-negative balances.
- Each service connects with its own database user that can access only its own database.

### 7.5 Inter-service calls (Phase 1)
- Retry and circuit breaker apply to **synchronous** calls. Asynchronous notifications are best-effort until the Phase 5 outbox: one attempt with a 2 s timeout, then log and drop.
- Synchronous calls go through `client/` interfaces with `RestClient` implementations, timeouts (connect 2 s, read 3 s), Resilience4j retry (max 3, exponential backoff, **only for idempotent calls or calls carrying an Idempotency-Key**) and a circuit breaker.
- Synchronous calls made inside a gateway request must fit the gateway's 5 s response timeout: a retry only starts while less than 1 s of the call has passed (`retry-within`), and background jobs take over after that.
- Forward the caller's `Authorization` header and `X-Correlation-Id`, except where a service token is specified (6.3–6.5). Scheduled jobs create their own correlation ID.
- Map downstream failures to `503 DOWNSTREAM_UNAVAILABLE`, never leak stack traces.

### 7.6 Logging
- Structured JSON console logs (Spring Boot structured logging, e.g. `logging.structured.format.console: ecs`) in non-local profiles; readable text in `local`.
- Every log line carries `correlationId` (MDC). Log business events at INFO (loan decided, payment completed) with masked identifiers; never log request bodies containing personal data.

### 7.7 Performance baseline (directly addresses the scenario's thread and pool exhaustion)
- Virtual threads on; HikariCP pool size explicit (default 10 per instance); container-aware JVM flags in Docker: `JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"`.
- No blocking calls inside the gateway's reactive pipeline.

### 7.8 `metrics` module (CloudWatch, `aws` profile only)
Used by all six services, the gateway included (it may not use `common`). It is active only in the `aws` profile; elsewhere nothing is published. Namespace `ApexBank`, step 1 minute, dimension `application` (the service name). Every custom metric costs money, so only these names are published:
- `jvm.memory.used.value` (heap only)
- `jvm.gc.pause.count`, `jvm.gc.pause.sum`, `jvm.gc.pause.max`
- `jvm.threads.live.value`
- `process.cpu.usage.value`
- `http.server.requests.count`, `http.server.requests.percentile.value` (p95), both also with the dimension `outcome`; actuator requests are not counted

---

## 8. Testing requirements

| Level | Tooling | Required for |
|---|---|---|
| Unit | JUnit 5, AssertJ, Mockito | All domain logic: scoring rules, interest maths, ledger posting, idempotency hashing, masking, validators |
| Web slice | `@WebMvcTest` + `spring-security-test` (`jwt()` post-processor) | Every controller: 2xx, 400, 401, 403 cases |
| Integration | `@SpringBootTest` + Testcontainers PostgreSQL (`@ServiceConnection`) + WireMock for downstream services | Repositories, Flyway migrations, full request flows, idempotent replays, concurrency on wallets |
| E2E | Newman golden path against Docker Compose | Phase exit (Section 11) |

- Test names describe behaviour: `rejectsLoanWhenKycNotVerified()`.
- Money tests must cover rounding and boundaries (exactly 5,000.00, 100,000.00, 0.01, 200,000.00).
- Payment-service must include a concurrency test: N parallel transfers from one wallet never produce a negative balance or an unbalanced ledger.
- JaCoCo: `check` goal bound to `verify`, **≥ 70% line coverage per service module**, excluding `*Application`, `config/*` and DTO records.
- Integration tests run in the Maven `verify` phase (Failsafe, `*IT.java`); unit tests in `test` (Surefire, `*Test.java`).

---

## 9. Docker and local environment

### 9.1 Dockerfile (one per service, build context = repo root)
- **No Maven in the image build** (changed 2026-12-16, approved by the human): the image contains the jar that Maven built and tested, so a run of tests and the image it ships cannot differ, and image builds do not download from Maven Central. Package first with `./mvnw -B -q package -DskipTests` (or `scripts/build-images.sh`, which does both steps). In CI the `build-test` job uploads the tested jars (`service-jars` artifact, with SHA-256 sums) and the `images` and `e2e` jobs download them.
- Stage 1: `eclipse-temurin:21.x-jre`, pinned (tag and digest) once in `deploy/base-images/Dockerfile` and passed as `ARG BASE_IMAGE` (no default) by `scripts/compose.sh`, `scripts/build-images.sh` and CI (changed 2026-12-17 so Dependabot can update it) — copy `services/<name>/target/<name>-*.jar` and extract its layers (`java -Djarmode=tools -jar app.jar extract --layers`). `.dockerignore` lets only those jars in from `target/`.
- Stage 2: the same pinned base — first one layer that patches the OS at build time (`apt-get update && apt-get -y upgrade --no-install-recommends && rm -rf /var/lib/apt/lists/*`; changed 2026-12-23, so a fixed Ubuntu package does not wait for a new Temurin tag; the Trivy gate stays and Dependabot still moves the base pin), then create user `app` (UID 10001), copy the layers (least frequently changed first), `USER app`, `EXPOSE <port>`, set `JAVA_TOOL_OPTIONS`, `ENTRYPOINT ["java", ...]`.
- Build: `scripts/build-images.sh [service...]`, or after packaging `docker build -f services/<name>/Dockerfile -t apexbank/<name>:local .`
- Multi-architecture readiness (amd64 + arm64) — no architecture-specific binaries.

### 9.2 Docker Compose (`deploy/local/docker-compose.yml`)
- `postgres:16-alpine` with a health check (`pg_isready`) and `postgres/init/01-create-databases.sh` that creates the five databases and five users with passwords read from environment variables (from `.env`).
- Six service containers built from their Dockerfiles, `SPRING_PROFILES_ACTIVE=local`, env vars from `.env`, JWT PEM files mounted read-only at `/run/secrets/`.
- **Only the gateway port 8080 is published** (plus Postgres 5432 bound to `127.0.0.1` for debugging). All other services are reachable only on the Compose network.
- `restart: on-failure` for services; services depend on Postgres being healthy; the gateway starts last.

### 9.3 Local commands
```bash
./scripts/gen-jwt-keys.sh                       # once: creates deploy/local/secrets/*.pem
./scripts/init-local-env.sh                     # once: creates deploy/local/.env with random secrets
./mvnw -B verify                                # build + all tests
./scripts/build-images.sh                       # jars (Maven), then the six images built from them
./scripts/compose.sh up -d --wait               # docker compose + the base image pins
./scripts/golden-path.sh                        # Newman E2E against http://localhost:8080
./scripts/check-ledger.sh                       # every ledger transaction balances
./scripts/compose.sh down -v
```

---

## 10. The golden path (must pass at the end of every phase)

Implemented as `tests/e2e/golden-path.postman_collection.json`, using unique emails per run (e.g., timestamp), executed by `scripts/golden-path.sh`:

1. Gateway health is UP.
2. Register customer A and customer B; log both in; store tokens.
3. `GET /api/v1/customers/me` without a token → `401`.
4. Both upsert profiles; both submit KYC with a valid NIC → `VERIFIED`. The two NICs must differ, and be new on every run (a NIC can be verified only once).
5. B calls `GET /api/v1/wallets/me` (wallet created, balance 0.00).
6. A applies for a loan of 50,000.00 LKR over 6 months → `201`, decision `APPROVED`, status `DISBURSED`.
7. A's wallet balance = 50,000.00.
8. A pays B 10,000.00 with Idempotency-Key K → `201 COMPLETED`.
9. Replay the same request with K → same `paymentId`; A's balance still 40,000.00.
10. Same K with a different amount → `422 IDEMPOTENCY_KEY_REUSED`.
11. A pays B 150,000.00 → `422 INSUFFICIENT_FUNDS`.
12. Balances: A = 40,000.00, B = 10,000.00.
13. B requests A's loan by ID → `403`.
14. Polling for up to 10 seconds (notifications are asynchronous; order not asserted), A's notifications include `LOAN_APPROVED`, `LOAN_DISBURSED`, `PAYMENT_SENT`; B's include `PAYMENT_RECEIVED`.
15. `GET /internal/v1/customers/{id}` through the gateway → `404`.
16. `scripts/check-ledger.sh` reports 0 unbalanced transactions.

---

## 11. Definition of Done (every task)

- [ ] Code matches this file and the OpenAPI contract
- [ ] `./mvnw -B verify` passes (tests + coverage ≥ 70%)
- [ ] New behaviour has unit and integration tests, including failure cases (400/401/403/422)
- [ ] No secrets committed; new config uses placeholders; `.env.example` updated if new variables were added
- [ ] Flyway migration added for any schema change
- [ ] Dockerfile builds; service starts in Docker Compose and reports `UP`
- [ ] README / docs updated if behaviour, commands or variables changed
- [ ] PR description filled in using the template, with commands run and their results
- [ ] **Phase exit only:** golden path passes and evidence saved under `docs/evidence/phase-N/`

---

## 12. Pull request template content (`.github/pull_request_template.md`)

```markdown
## What
<!-- one paragraph -->
## Why / phase
Phase: <0-7> — Task: <id from the agent prompt>
## How tested
- [ ] ./mvnw -B verify
- [ ] Docker Compose up, service healthy
- [ ] Golden path (if phase exit)
## Security checklist
- [ ] No secrets, keys or credentials added
- [ ] Inputs validated; ownership checks on new endpoints
- [ ] No sensitive data logged
## Contract
- [ ] No OpenAPI change  /  [ ] OpenAPI changed and approved by: ___
```

---

## 13. Phase boundaries (what NOT to build yet)

| Phase | In scope | Do NOT add yet |
|---|---|---|
| 0 | Repo hygiene, Maven skeleton, OpenAPI contracts, ADRs, docs | Business logic |
| 1 | Six services, Postgres, JWT, Docker, Compose, Newman golden path | AWS SDK / Spring Cloud AWS, SQS/SNS, S3, Terraform, GitHub Actions workflows |
| 2 | GitHub Actions CI: Gitleaks, Maven, SonarQube, Dependency-Check, Compose + Newman, Docker build, Trivy, SBOM | AWS deployment |
| 3 | Terraform, ECS Fargate, RDS, Secrets Manager via Spring Cloud AWS, OIDC CD; ECS pulls the public GHCR images; rolling deploy with circuit-breaker rollback | Multi-region |
| 4 | Network isolation, IAM least privilege, KMS, WAF, governance | — |
| 5 | Outbox + SNS/SQS, inbox idempotency, S3 storage classes and Object Lock, DR | — |
| 6 | CloudWatch metrics, alarms, dashboard, autoscaling, k6 load test, FinOps (ADOT, Application Signals and X-Ray are design only) | — |

**Design seams to keep now so later phases are a swap, not a rewrite:** `LoanEventPublisher`, `PaymentEventPublisher`, `AuditArchive`, `DocumentStore`, and JWT key properties that accept either a PEM string or a file location.

---

## 14. Things only the human does

- Merge pull requests; configure branch protection.
- Create and secure the AWS account and budgets; sign in with `aws login` (AWS Builder ID).
- Provide or approve any cloud credentials (the agent never receives long-lived AWS keys).
- Approve contract changes, new dependencies and ADR decisions.
- Rewrite ADRs and report sections in the team's own words.

---

## 15. Terraform and AWS rules (proposed, needs the human's approval)

- Terraform `>= 1.11`; AWS provider `~> 6.x`; `.terraform.lock.hcl` is committed.
- Region `ap-southeast-2`. **Free plan only**, never a paid plan.
- Every resource is tagged `Project=apexbank`.
- No secrets in Terraform code, variables, outputs or state.
- The agent never runs `terraform apply`, `destroy` or `import`, never reads AWS credentials and never calls AWS.
- Design: `docs/adr/0008-aws-deployment-target.md`. Tasks: `docs/agent-prompts/phase-3.md`.

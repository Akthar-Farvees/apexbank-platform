# Agent Prompt — Phase 0 and Phase 1 (ApexBank Platform)

> **How to use this prompt**
> - Prerequisites (human): the repo exists, `AGENTS.md` is committed at the root, the plan is exported to `docs/plan.md`, and (for Claude Code) `CLAUDE.md` contains `@AGENTS.md`.
> - Paste **everything below the line** into your agent as one message. The agent works through the tasks in order and **stops at every 🛑 CHECKPOINT** for your review.
> - If your agent loses context on long runs, paste the "Global instructions" section plus **one task at a time** instead.
> - Merge each task's branch/PR before telling the agent to continue, so every task builds on reviewed work.

---

## Role

You are a senior Java/Spring Boot engineer implementing the ApexBank micro-lending and P2P payment platform for a university cloud-computing project that targets the highest marks. You write production-quality, secure, well-tested code.

## Global instructions (apply to every task)

1. Read `AGENTS.md` completely before starting, and re-read the relevant sections before each task. **`AGENTS.md` overrides anything in this prompt if they conflict — tell me about the conflict.**
2. Read `docs/plan.md`, sections "Phase 0" and "Phase 1". Build only what those phases need (`AGENTS.md` Section 13).
3. For each task: create the branch named in the task, write a short plan, implement, test, verify, commit with Conventional Commits, then open a PR (if you can use `gh`) or leave the branch ready and tell me.
4. Finish every task with a **Task Report**:
   - Summary of what was built
   - Files created/changed
   - Commands run and their results (paste the key output lines)
   - Acceptance criteria — each one marked ✅ or ❌ with a note
   - Open questions / follow-ups
5. Never commit secrets. Never weaken or skip tests. Never change an approved OpenAPI contract without asking.
6. If something is ambiguous, choose the option most consistent with `AGENTS.md`, state the assumption in the Task Report, and continue — except at checkpoints, where you stop.

---

# PHASE 0 — Foundations

### Task 0.1 — Understand and confirm versions
**Branch:** none (no code yet)
1. Summarize the six services, the golden path and the Phase 0/1 scope in at most 15 bullet points, so I can confirm you understood.
2. Determine the exact versions to pin: Spring Boot, Spring Cloud, Spring Cloud AWS (for future compatibility), springdoc-openapi, Testcontainers, Resilience4j (via Spring Cloud), Bucket4j, WireMock, JaCoCo, Maven plugins. Follow the rule in `AGENTS.md` Section 4 (newest Boot line that Spring Cloud AWS officially supports; fallback 3.5.x / 2025.0.x / 3.4.x). Show them as a table with the reason for each choice.

🛑 **CHECKPOINT 0.1** — stop and wait for my confirmation of the summary and versions.

---

### Task 0.2 — Repository hygiene
**Branch:** `chore/p0-repo-hygiene`
Create:
- `.gitignore` — Java, Maven (`target/`), IntelliJ/VS Code/Eclipse files, OS files, `deploy/local/.env`, `deploy/local/secrets/`, `*.pem`, `*.key`, `*.p12`, `*.jks`, `newman/` reports.
- `.gitattributes` — normalize line endings (`* text=auto`, `*.sh text eol=lf`, `mvnw text eol=lf`).
- `.editorconfig` — UTF-8, LF, 4-space Java, 2-space YAML/JSON.
- `README.md` — project purpose, architecture summary (six services table), prerequisites (JDK 21, Docker, Node for Newman), and the local commands from `AGENTS.md` Section 9.3 (mark Phase 1 items as "available after Phase 1").
- `.github/pull_request_template.md` — exactly the content in `AGENTS.md` Section 12.
- `.pre-commit-config.yaml` with the Gitleaks hook, and `.gitleaks.toml` extending the default rules (no broad allowlists).
- `CLAUDE.md` containing only `@AGENTS.md` (if not already present).
- `docs/evidence/phase-0/` … `docs/evidence/phase-7/` each with a `.gitkeep`.

**Acceptance criteria**
- [ ] `git status` clean after commit; ignored paths verified with `git check-ignore -v deploy/local/.env deploy/local/secrets/x.pem`
- [ ] README renders correctly and lists all commands
- [ ] `pre-commit run --all-files` passes (if pre-commit is installed; otherwise state it was not run)

---

### Task 0.3 — Maven multi-module skeleton
**Branch:** `chore/p0-maven-skeleton`
1. Add the Maven Wrapper (`./mvnw`, `mvnw.cmd`, `.mvn/wrapper/`).
2. Parent `pom.xml` (`lk.apexbank:apexbank-platform`, packaging `pom`):
   - `<properties>`: `java.version=21`, `maven.compiler.release=21`, UTF-8, all pinned versions from Task 0.1.
   - `<dependencyManagement>`: Spring Boot BOM, Spring Cloud BOM, Spring Cloud AWS BOM (managed only, not used yet), Testcontainers BOM, plus springdoc, Bucket4j, WireMock versions.
   - `<pluginManagement>`: `maven-compiler-plugin` (release 21, `-parameters`), `maven-surefire-plugin` (`*Test.java`), `maven-failsafe-plugin` (`*IT.java`, bound to `integration-test`/`verify`), `jacoco-maven-plugin` (`prepare-agent`, `report`, and `check` at 0.70 line coverage bound to `verify`, excluding `**/*Application.class`, `**/config/**`, `**/api/dto/**`), `spring-boot-maven-plugin` (layered jar).
   - `<modules>`: `common`, and the six `services/*` modules.
3. `common` module (`lk.apexbank:common`): a jar with a placeholder `package-info.java` for now (real code in Task 1.1). Disable the JaCoCo check for `common` until it has code (re-enable in Task 1.1).
4. Each service module: `pom.xml` (parent = root), `spring-boot-starter-actuator`, `spring-boot-starter-test`; `<Name>Application.java` in its base package; `application.yml` with `spring.application.name`, `server.port` (from `AGENTS.md` Section 6), and the actuator settings from Section 7.3; one test `<Name>ApplicationTest` that loads the context. (Do not add web/JPA/security dependencies yet unless needed for the context test — they come in Phase 1 tasks.) Temporarily set the JaCoCo check to skip (`jacoco.skip.check=true` property) in service modules until Phase 1 adds real code.

**Acceptance criteria**
- [ ] `./mvnw -B verify` succeeds from a clean clone
- [ ] `./mvnw -B -q dependency:tree -pl services/payment-service` resolves with no SNAPSHOT dependencies
- [ ] Module and package names exactly match `AGENTS.md` Section 5

---

### Task 0.4 — OpenAPI contracts (contract-first)
**Branch:** `docs/p0-openapi-contracts`
Create one OpenAPI 3.0.3 file per business service in `contracts/openapi/`: `identity.yaml`, `customer.yaml`, `loan.yaml`, `payment.yaml`, `notification.yaml`. Derive every endpoint, field, rule, status code and error code from `AGENTS.md` Sections 6 and 7.2. Each file must include:
- `info` (title, version `1.0.0`), `servers` (`http://localhost:8080` via gateway), tags.
- `components.securitySchemes.bearerAuth` (HTTP bearer, JWT) applied to all endpoints except register, login and JWKS.
- Shared schemas repeated per file (or a `common.yaml` referenced with `$ref`): `ProblemDetail` (RFC 9457 + `errorCode`, `correlationId`, `fieldErrors[]`), `Page<T>` structure, `Money` amount (number, 2 decimals, `multipleOf: 0.01`).
- Request/response schemas with `required`, formats (`uuid`, `email`, `date-time`), patterns (phone, NIC), min/max for amounts and terms, enums for statuses/types/error codes.
- The `Idempotency-Key` header parameter (required) on `POST /api/v1/loans`, `POST /api/v1/payments`, `POST /internal/v1/disbursements`.
- Internal endpoints (`/internal/v1/...`) marked with tag `internal` and a description "Not routed by the API gateway".
- At least one realistic example per request and success response (LKR amounts, Sri Lankan phone/NIC formats, fake names).
- Every documented error response (400/401/403/404/409/413/422/429/503 as applicable) referencing `ProblemDetail`.
Also create `contracts/README.md` describing the gateway route table (`AGENTS.md` 6.6) and the golden path mapped to endpoints.

**Validation:** run `npx @redocly/cli lint contracts/openapi/*.yaml` (or Spectral) and fix all errors; warnings must be explained in the Task Report.

**Acceptance criteria**
- [ ] Five valid OpenAPI files; linter passes with 0 errors
- [ ] Every endpoint in `AGENTS.md` Section 6 is present, and nothing extra
- [ ] Every golden-path step in `AGENTS.md` Section 10 maps to a documented endpoint and response

🛑 **CHECKPOINT 0.4** — stop. I will review and approve the contracts. After approval, they are frozen for Phase 1.

---

### Task 0.5 — Architecture Decision Records (drafts for the team to rewrite)
**Branch:** `docs/p0-adrs`
Create `docs/adr/README.md` (index) and these ADRs in MADR format (Context, Decision Drivers, Considered Options, Decision Outcome, Consequences, Status: **Proposed**), each linked to the scenario's problems (3,000% spikes, thread/pool exhaustion, RPO 0, 99.99%, sub-second latency, no hardcoded secrets):
- `0001-hosting-ecs-fargate.md` — Amazon ECS on Fargate vs Amazon ECS Express Mode vs Amazon EC2 (IaaS) vs EKS; scaling, operations, cost, shared responsibility.
- `0002-database-per-service.md` — database per service on RDS PostgreSQL vs shared schema.
- `0003-communication-sync-then-async.md` — synchronous REST in Phase 1 with Resilience4j and idempotency; transactional outbox + SNS/SQS in Phase 5; why P2P payments stay synchronous.
- `0004-infrastructure-as-code-terraform.md` — Terraform vs CloudFormation vs AWS CDK (Java).
- `0005-secrets-manager-and-iam-task-roles.md` — Secrets Manager + KMS + IAM task roles vs environment variables vs Parameter Store; rotation; why the Java app fetches at runtime.
- `0006-jwt-rs256-with-jwks.md` — RS256 tokens from identity-service with JWKS vs shared HMAC secret vs Amazon Cognito; KMS signing as future option.
Keep each ADR to about one page, factual, no marketing language.

**Acceptance criteria**
- [ ] Six ADRs + index, all Status: Proposed
- [ ] Each ADR lists at least three options with honest trade-offs

---

### Task 0.6 — Architecture overview doc
**Branch:** `docs/p0-architecture`
Create `docs/architecture.md` with:
- A Mermaid diagram of the Phase 1 local architecture (gateway → services → Postgres databases, internal calls loan→customer, loan→payment, loan→notification, payment→notification).
- A Mermaid diagram of the target AWS architecture (ALB + WAF, ECS Fargate in private subnets across 3 AZs, RDS, SNS/SQS, S3, Secrets Manager, ECR, CloudWatch) — clearly labelled "target, built in Phases 3–6".
- A Mermaid sequence diagram of the golden path (loan apply → KYC check → decision → disbursement → notification).
- The service catalog table and data-ownership rule from `AGENTS.md`.

**Acceptance criteria**
- [ ] Diagrams render on GitHub (valid Mermaid)

🛑 **CHECKPOINT PHASE 0 EXIT** — stop and produce `docs/evidence/phase-0/README.md` listing: links to ADRs, contracts, architecture doc, and screenshots I must take (branch protection, AWS budget alerts). Then give me the human-only Phase 0 checklist from `docs/plan.md` (branch protection, AWS account security, budgets, tags) so I can complete it before Phase 1.

---

# PHASE 1 — Core microservices running locally

Build order (dependencies first): **common → local infra → identity → gateway → customer → notification → payment → loan → golden path.** Remove the temporary JaCoCo skip in each module as you implement it; each service must meet ≥ 70% line coverage.

### Task 1.1 — `common` module
**Branch:** `feat/p1-common`
Implement everything in `AGENTS.md` Section 7.1:
- `ErrorCode` enum (include at least: `VALIDATION_FAILED`, `AUTH_FAILED`, `UNAUTHENTICATED`, `PAYLOAD_TOO_LARGE`, `FORBIDDEN`, `NOT_FOUND`, `CONFLICT`, `IDEMPOTENCY_KEY_REQUIRED`, `IDEMPOTENCY_KEY_REUSED`, `INSUFFICIENT_FUNDS`, `SELF_TRANSFER`, `RECIPIENT_NOT_FOUND`, `KYC_NOT_VERIFIED`, `AMOUNT_OUT_OF_RANGE`, `EXISTING_ACTIVE_LOAN`, `DOWNSTREAM_UNAVAILABLE`, `RATE_LIMITED`, `INTERNAL_ERROR`) and `ApiException` subclasses mapping to HTTP statuses.
- `ProblemDetailsAdvice` (`@RestControllerAdvice`) handling `ApiException`, `MethodArgumentNotValidException`, `ConstraintViolationException`, `AccessDeniedException`, missing headers, malformed JSON, and a generic fallback (`500`, no stack trace, logged with correlation ID).
- Custom `AuthenticationEntryPoint` and `AccessDeniedHandler` (servlet) so every `401`/`403`, including those raised by Spring Security before a controller runs, is ProblemDetail with `errorCode` (`UNAUTHENTICATED`/`FORBIDDEN`) and `correlationId`.
- `CorrelationIdFilter` + MDC + outbound `ClientHttpRequestInterceptor` forwarding `X-Correlation-Id` and `Authorization`.
- `Money` utilities, `Masking` utilities (NIC, phone, UUID tail), `CurrentUser`, `OwnershipGuard`.
- `@AutoConfiguration` registering the above plus a resource-server customizer that validates issuer `apexbank-identity` and audience `apexbank-api` (configurable), registered in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.
- Unit tests for every utility and the advice (≥ 70% coverage).

**Acceptance criteria**
- [ ] `./mvnw -B verify -pl common` passes with coverage check enabled
- [ ] No dependency on any service module; gateway does not depend on `common`

---

### Task 1.2 — Local infrastructure
**Branch:** `feat/p1-local-infra`
- `scripts/gen-jwt-keys.sh` — generates an RSA 2048 key pair (PKCS#8 private, X.509 public) into `deploy/local/secrets/` with `chmod 600` on the private key; refuses to overwrite unless `--force`.
- `deploy/local/.env.example` — every variable used anywhere (`POSTGRES_PASSWORD`, `IDENTITY_DB_PASSWORD`, `CUSTOMER_DB_PASSWORD`, `LOAN_DB_PASSWORD`, `PAYMENT_DB_PASSWORD`, `NOTIFICATION_DB_PASSWORD`, `JWT_KEY_ID`, `LOAN_SERVICE_CLIENT_SECRET`, `PAYMENT_SERVICE_CLIENT_SECRET`, service URLs including `IDENTITY_SERVICE_URL`, etc.) with obviously fake values like `change-me-locally`.
- `deploy/local/postgres/init/01-create-databases.sh` — creates `identity_db`, `customer_db`, `loan_db`, `payment_db`, `notification_db`, each with its own user/password from env vars; each user owns only its database; revoke `CONNECT` on other databases from `PUBLIC`.
- `deploy/local/docker-compose.yml` — Postgres only for now (services are added in their tasks), health check, named volume, port `127.0.0.1:5432:5432`.
- `scripts/check-ledger.sh` — runs (via `docker compose exec postgres psql`) a query that lists ledger transactions where debits ≠ credits or entry count ≠ 2, and prints `UNBALANCED: <n>`; exits non-zero if n > 0. (The table will exist after Task 1.7.)

**Acceptance criteria**
- [ ] `docker compose ... up -d postgres` → healthy; five databases and users exist (show `\l` and `\du` output)
- [ ] A service user cannot connect to another service's database (show the failed attempt)
- [ ] No real secret committed; `.env` and `secrets/` ignored

---

### Task 1.3 — identity-service
**Branch:** `feat/p1-identity-service`
Implement `AGENTS.md` 6.1 exactly as in `contracts/openapi/identity.yaml`:
- Dependencies: web, security, oauth2-resource-server (for Nimbus/JOSE classes), data-jpa, postgresql, flyway, validation, actuator, springdoc, `common`.
- Flyway `V1__init.sql`: `app_user(id UUID PK, email UNIQUE, password_hash, full_name, roles, failed_login_count, locked_until, created_at, updated_at)`.
- Registration with password policy; email normalized to lowercase; duplicate → `409 CONFLICT`.
- Login with BCrypt(12), lockout (5 failures → 15 min), generic `401 AUTH_FAILED` (a locked account gets the identical response; log the lock reason internally only). Password at most 72 characters and 72 UTF-8 bytes.
- `JwtKeyProvider` loading the RSA key pair from `apexbank.jwt.private-key`/`public-key` (PEM string, preferred) or `*-location` (file), with `apexbank.jwt.key-id`; fail fast at startup if missing.
- Token issuing via `NimbusJwtEncoder` with claims from `AGENTS.md` 6.1; TTL from `apexbank.jwt.ttl` (default 15m).
- `GET /.well-known/jwks.json` returning only the public key.
- `POST /internal/v1/service-tokens` (HTTP Basic, 5-minute tokens, clients and scopes per `AGENTS.md` 6.1); client secrets from env vars, BCrypt hashes only, fail fast if missing. Tests: valid credentials give the right `sub` and `scope`; wrong secret and unknown client → `401 AUTH_FAILED`.
- Security config: register/login/JWKS/health public; service-tokens HTTP Basic only; everything else authenticated; stateless; CSRF disabled with a comment explaining why.
- Dockerfile per `AGENTS.md` 9.1; add the service to Compose with env vars and the mounted PEM files.
- Tests: unit (password policy, lockout logic, claims), `@WebMvcTest` (validation errors, 401, 409), Testcontainers IT (register → login → token verifies against JWKS; lockout after 5 failures; tokens contain no sensitive data).

**Acceptance criteria**
- [ ] `./mvnw -B verify -pl services/identity-service -am` passes, coverage ≥ 70%
- [ ] In Compose: register + login returns a JWT; decoding shows `iss`, `aud`, `sub`, `roles`, `exp`, `kid` header
- [ ] Starting without the key config fails fast with a clear error message

---

### Task 1.4 — api-gateway
**Branch:** `feat/p1-api-gateway`
Implement `AGENTS.md` 6.6:
- Spring Cloud Gateway (reactive), reactive resource server using identity's JWKS URI (`${IDENTITY_JWKS_URI:http://identity-service:8081/.well-known/jwks.json}`), issuer/audience validation.
- Route table exactly as specified, downstream URIs from properties; `/internal/**` → `404`.
- Global filters: correlation ID (create/forward/echo), in-memory token-bucket rate limiting (per `sub`; login per IP) returning `429` with `Retry-After` and a ProblemDetail body; request size limit 1 MB; connect/response timeouts.
- Custom reactive `ServerAuthenticationEntryPoint` and `ServerAccessDeniedHandler` so every `401`/`403` from the security filter chain is ProblemDetail with `errorCode` and `correlationId`.
- CORS: deny by default, allowed origins from a property (empty by default).
- Problem Details JSON for gateway errors (401, 404, 429, 503).
- Dockerfile + Compose entry (the only published service port, 8080).
- Tests: route tests with WireMock-backed downstreams; JWT valid/invalid/expired/wrong-audience; `/internal/**` blocked; rate limit triggers `429`; correlation ID generated and preserved.

**Acceptance criteria**
- [ ] `./mvnw -B verify -pl services/api-gateway` passes, coverage ≥ 70%
- [ ] In Compose: `POST /api/v1/auth/login` works through `:8080`; `/api/v1/customers/me` without a token → `401`; `/internal/v1/customers/x` → `404`

---

### Task 1.5 — customer-service
**Branch:** `feat/p1-customer-service`
Implement `AGENTS.md` 6.2 per `customer.yaml`:
- Flyway: `customer(id UUID PK = user id, full_name, phone, nic, address, kyc_status, kyc_document_type, kyc_verified_at, created_at, updated_at)` with `CHECK` on `kyc_status`.
- `PUT/GET /api/v1/customers/me`, `POST /api/v1/customers/me/kyc` (simulated rule), `GET /internal/v1/customers/{id}` (sub must equal id → else `403`).
- `DocumentStore` interface with a no-op implementation (Phase 5 → S3).
- Mask NIC and phone in every log line.
- Dockerfile + Compose entry.
- Tests: validators (phone, NIC old/new formats), KYC rule, ownership `403`, IT with Testcontainers.

**Acceptance criteria**
- [ ] `./mvnw -B verify -pl services/customer-service -am` passes, coverage ≥ 70%
- [ ] Through the gateway: profile upsert, KYC `VERIFIED` for a valid NIC, `REJECTED` for a mismatch

---

### Task 1.6 — notification-service
**Branch:** `feat/p1-notification-service`
Implement `AGENTS.md` 6.5 per `notification.yaml`:
- Flyway: `notification(...)`, `audit_record(... payload JSONB ...)`, and a trigger function that raises an exception on `UPDATE` or `DELETE` of `audit_record`.
- `POST /internal/v1/notifications` (service token with scope `notifications:send` only), `GET /api/v1/notifications/me` (paged, newest first).
- `AuditArchive` interface with a database implementation; simulated channel logs a masked message.
- Dockerfile + Compose entry.
- Tests: service token with `notifications:send` accepted; service token without that scope → `403`; user token (even for the same customer) → `403`; service token on `/api/v1/notifications/me` → `401`; paging, IT proving `UPDATE`/`DELETE` on `audit_record` fail.

**Acceptance criteria**
- [ ] `./mvnw -B verify -pl services/notification-service -am` passes, coverage ≥ 70%
- [ ] Attempting `UPDATE audit_record ...` in psql fails with the trigger's error

---

### Task 1.7 — payment-service (most critical — money correctness)
**Branch:** `feat/p1-payment-service`
Implement `AGENTS.md` 6.4 per `payment.yaml`:
- `ledger_transaction` has `note VARCHAR(140)`; `paymentId` = `ledger_transaction.id`; never log the payment note.
- Flyway: `wallet`, `ledger_transaction`, `ledger_entry`, `idempotency_record`, constraints (`CHECK balance >= 0` for customer wallets, enum checks, FKs, unique `(idempotency_key, caller_id)`), indexes, and the seeded `SYSTEM` wallet `LOAN_POOL` with `100000000.00`.
- `LedgerService` that posts exactly one DEBIT + one CREDIT per transaction and updates both balances in one `@Transactional` method; pessimistic row locks (`SELECT ... FOR UPDATE` in ascending wallet-id order, 2 s lock timeout → `409`), with `@Version` as a safety net.
- `IdempotencyService`: required header, SHA-256 hash of the canonical request body, store response in the same transaction, replay on same key + same hash, `422 IDEMPOTENCY_KEY_REUSED` on mismatch; scheduled purge after 24 h.
- Endpoints: wallets (`/me`, `/me/transactions`), payments (create, get), internal disbursements (service token with scope `payments:disburse` only, any user token → `403`; idempotency `caller_id` = body `customerId`; unique disbursement `reference_id`).
- Cached service token (refreshed before expiry) for post-commit notifications.
- Business rules: limits from `@ConfigurationProperties`, `SELF_TRANSFER`, `RECIPIENT_NOT_FOUND`, `INSUFFICIENT_FUNDS`.
- `PaymentEventPublisher` interface; HTTP implementation calling notification-service in an `AFTER_COMMIT` + `@Async` listener (bounded executor, MDC `TaskDecorator`, 2 s timeout, service token, failures logged only; `AGENTS.md` 6.4).
- Disbursements: look up an existing `DISBURSEMENT` transaction for the `loanId` before posting and return it (same `201`) if `customerId`, amount and currency match, else `422`.
- Dockerfile + Compose entry.
- Tests (mandatory):
  - Unit: posting rules, limits, rounding at boundaries (0.01, 200,000.00), hash canonicalization.
  - IT: transfer success; insufficient funds leaves balances unchanged; idempotent replay returns the same `paymentId` and debits once; key reuse with a different body → `422`; disbursement idempotency with `loan-<id>`.
  - Auth ITs: service token with `payments:disburse` accepted; wrong scope → `403`; any user token, the customer's own included, → `403`; a retry with the same key pays once.
  - Disbursement replay after the idempotency record is deleted returns the original result and pays once; same `loanId` with a different customer or amount → `422`.
  - A slow or down notification-service (WireMock) does not delay or fail the payment or disbursement response.
  - **Concurrency IT:** 20 parallel transfers of 1,000.00 from a wallet holding 10,000.00 → exactly 10 succeed, final balance 0.00, never negative, every transaction balanced.

**Acceptance criteria**
- [ ] `./mvnw -B verify -pl services/payment-service -am` passes, coverage ≥ 70%
- [ ] `scripts/check-ledger.sh` prints `UNBALANCED: 0` after running the ITs' scenarios in Compose

---

### Task 1.8 — loan-service
**Branch:** `feat/p1-loan-service`
Implement `AGENTS.md` 6.3 per `loan.yaml`:
- Flyway: `loan(id, customer_id, amount, term_months, purpose, interest_rate_monthly, total_repayable, monthly_installment, status, decision_reasons, idempotency_key, request_hash, created_at, updated_at, version)` with checks; unique `(customer_id, idempotency_key)` so a replayed application returns the same loan; partial unique index on `(customer_id) WHERE status IN ('SUBMITTED','APPROVED','DISBURSEMENT_PENDING','DISBURSED')`, whose violation yields a `REJECTED` loan with `EXISTING_ACTIVE_LOAN`; same key with a different body → `422 IDEMPOTENCY_KEY_REUSED`.
- `LoanScoringService` implementing rules 1–5 from `@ConfigurationProperties("apexbank.loan")`.
- `CustomerClient` (GET internal customer → KYC status) and `PaymentClient` (POST internal disbursement with `Idempotency-Key: loan-<loanId>`), both `RestClient` + Resilience4j retry/circuit breaker/timeouts, forwarding the correlation ID. `CustomerClient` forwards the user's JWT; `PaymentClient` always sends the cached service token (scope `payments:disburse`).
- Flow: decide → commit `APPROVED`/`REJECTED` → (if approved) disburse → `DISBURSED` or `DISBURSEMENT_PENDING`; `@Scheduled` job every 30 s retrying `DISBURSEMENT_PENDING` loans and `APPROVED` loans whose `updated_at` is older than 60 s. Every disbursement attempt, inline or retried, uses the cached service token (refreshed before expiry); the user JWT is forwarded only on the inline customer lookup.
- `LoanEventPublisher` interface; HTTP implementation calling notification-service (`LOAN_APPROVED`/`LOAN_REJECTED`; `LOAN_DISBURSED` is sent by payment-service). Calls are `@Async` (bounded executor, MDC `TaskDecorator`, 2 s timeout, always the cached service token with scope `notifications:send`, never the user's token; `AGENTS.md` 6.3).
- Endpoints: create (idempotent), get by id (owner only → `403`), list mine (paged).
- Dockerfile + Compose entry.
- Tests: every scoring rule and boundary (4,999.99 / 5,000.00 / 100,000.00 / 100,000.01), interest maths, WireMock ITs for customer/payment success, payment-service down (→ `DISBURSEMENT_PENDING`, then retry job disburses once it recovers), a stale `APPROVED` loan (older than 60 s) is disbursed once while a fresh one is left alone, idempotent replay, ownership `403`, every disbursement call (inline and retried) carries the service token and never the user's token, every notification call carries the service token and never the user's token, and a **concurrency IT**: parallel applications from one customer give exactly one non-rejected loan, the others `REJECTED` with `EXISTING_ACTIVE_LOAN`; a slow or down notification-service does not delay or fail the loan response or disbursement.

**Acceptance criteria**
- [ ] `./mvnw -B verify -pl services/loan-service -am` passes, coverage ≥ 70%
- [ ] In Compose: stopping payment-service, applying for a loan, then starting payment-service leads to exactly one disbursement within ~30 s (show wallet balance and ledger)

---

### Task 1.9 — Golden path E2E
**Branch:** `test/p1-golden-path`
- `tests/e2e/golden-path.postman_collection.json` implementing all 16 steps of `AGENTS.md` Section 10 (step 14 polls notifications for up to 10 seconds), with Postman test scripts asserting status codes, response fields and balances; unique emails per run; variables chained between requests.
- `tests/e2e/local.postman_environment.json` (`baseUrl=http://localhost:8080`).
- `scripts/golden-path.sh`: waits until gateway health is `UP` (timeout 120 s), runs Newman (`npx newman` or the `postman/newman` Docker image), writes a JUnit/HTML report to `newman/` (git-ignored), then runs `scripts/check-ledger.sh`; exits non-zero on any failure.
- Update `README.md` with the full local run instructions.

**Acceptance criteria**
- [ ] From a clean state: `gen-jwt-keys.sh` → `.env` → `mvnw verify` → `compose up --build` → `golden-path.sh` passes all 16 steps
- [ ] Running `golden-path.sh` twice in a row passes both times

---

### Task 1.10 — Phase 1 exit verification and evidence
**Branch:** `docs/p1-exit-evidence`
1. Run the full sequence from a clean clone and paste the summarized outputs into the Task Report.
2. Verify the Phase 1 exit criteria from `docs/plan.md`:
   - [ ] `docker compose up` starts all six services and PostgreSQL (all healthy)
   - [ ] Newman golden path passes, including the idempotent replay charged only once
   - [ ] A request without a valid JWT is rejected at the gateway **and** at the service (show a direct in-network call, e.g. `docker compose exec loan-service curl ...` or a WireMock-free IT)
   - [ ] Secret scan: the `git grep` from `AGENTS.md` 2.6 and `gitleaks detect` find nothing; `.env` is ignored
   - [ ] `./mvnw -B verify` passes with coverage ≥ 70% in every service
3. Create `docs/evidence/phase-1/README.md` listing the evidence the team must capture for the report: decomposition diagram, Swagger UI pages (local profile), Newman report, ledger query output showing balanced entries, the concurrency test result, the payment-service-down recovery demo.
4. List any deviations from `AGENTS.md` or the contracts, technical debt, and recommendations for Phase 2.

🛑 **CHECKPOINT PHASE 1 EXIT** — stop. Phase 2 (DevSecOps CI) starts only after I confirm.

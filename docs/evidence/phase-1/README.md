# Phase 1 evidence

Verified on 2026-12-14 from a fresh clone of `main` (`a5d81ab`), with an empty Maven repository and the separate Compose project `apexbank-clean`, which was removed afterwards. Docker layers and the Newman package came from the local cache.

## Exit criteria

| Criterion (`docs/plan.md`, Task 1.10) | Result | Evidence |
|---|---|---|
| `docker compose up` starts all six services and PostgreSQL | Met: seven containers healthy | [clean-clone-run.txt](clean-clone-run.txt) |
| Newman golden path passes | Met: 26 requests, 56 assertions, 0 failures | [golden-path.txt](golden-path.txt) |
| A repeated payment with the same key is charged once | Met: same `paymentId`, one `TRANSFER` in the ledger | [golden-path.txt](golden-path.txt) (steps 08 to 10), [ledger.txt](ledger.txt) |
| A request without a valid JWT is rejected at the gateway and at the service | Met: `401` at both, without a token and with an invalid one | [auth-rejections.txt](auth-rejections.txt) |
| No secrets in the repository; `.env` ignored | Met: Gitleaks over the full history finds nothing; `git grep` finds no real secret | [secret-scan.txt](secret-scan.txt) |
| `./mvnw -B verify` passes with at least 70% line coverage in every module | Met: lowest is 96.3% | table below |

## Coverage and test counts

JaCoCo line coverage, unit and integration tests merged. `*Application`, `config/**` and `api/dto/**` are excluded (AGENTS.md section 8). No test failed or was skipped.

| Module | Lines covered | Line coverage | Unit tests | Integration tests |
|---|---|---|---|---|
| common | 260 / 266 | 97.7% | 59 | 0 |
| api-gateway | 258 / 268 | 96.3% | 87 | 0 |
| identity-service | 228 / 236 | 96.6% | 41 | 13 |
| customer-service | 105 / 107 | 98.1% | 41 | 16 |
| loan-service | 304 / 313 | 97.1% | 18 | 59 |
| payment-service | 312 / 321 | 97.2% | 11 | 38 |
| notification-service | 83 / 84 | 98.8% | 18 | 13 |
| **Total** | 1550 / 1595 | 97.2% | 275 | 139 |

## Golden path and ledger

- Golden path: 26 requests, 56 assertions, 0 failures. Balances after it: A = 40,000.00, B = 10,000.00.
- Ledger: 2 transactions (one disbursement of 50,000.00, one transfer of 10,000.00), one `DEBIT` and one `CREDIT` each. `UNBALANCED: 0`.
- Payment concurrency: parallel transfers never overdraw, a repeated request pays once, and opposite transfers do not deadlock ([concurrency-tests.txt](concurrency-tests.txt)).
- Payment-service down: the loan stayed `DISBURSEMENT_PENDING` and was paid exactly once, 37 s after the demo began waiting for the restarted service ([payment-down-recovery.txt](payment-down-recovery.txt)).

## Screenshots to take

Save them in this folder. Hide tokens, keys, email addresses and account IDs first. Start the stack as in the [root README](../../../README.md#run-it-locally).

| # | Screenshot | How | Done |
|---|---|---|---|
| 1 | Decomposition diagram | [`docs/architecture.md`](../../architecture.md) section 2, rendered on GitHub | ☐ |
| 2 | API reference: identity | `./scripts/docs-preview.sh`, then open `docs-preview/identity.html` in a browser | ☐ |
| 3 | API reference: customer | `./scripts/docs-preview.sh`, then open `docs-preview/customer.html` in a browser | ☐ |
| 4 | API reference: loan | `./scripts/docs-preview.sh`, then open `docs-preview/loan.html` in a browser | ☐ |
| 5 | API reference: payment | `./scripts/docs-preview.sh`, then open `docs-preview/payment.html` in a browser | ☐ |
| 6 | API reference: notification | `./scripts/docs-preview.sh`, then open `docs-preview/notification.html` in a browser | ☐ |
| 7 | All containers healthy | `docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env ps` | ☐ |
| 8 | Golden path summary table | `./scripts/golden-path.sh` | ☐ |
| 9 | Ledger with balanced debits and credits | the query below, then `./scripts/check-ledger.sh` | ☐ |
| 10 | Payment concurrency test result | `./mvnw -B verify -pl services/payment-service -am` (tests are in `PaymentIT`) | ☐ |
| 11 | Recovery when payment-service is down | `./scripts/demo/loan-demo.sh`, from "D applies while payment-service is down" | ☐ |
| 12 | A `401` without a token, at the gateway and inside the network | first command of each group in [auth-rejections.txt](auth-rejections.txt) | ☐ |

The gateway has no API of its own, so it has no contract.

**API reference.** `./scripts/docs-preview.sh` renders the contracts in `contracts/openapi/` with the Redocly CLI; no service has to be running. The pages load the Redoc viewer from a CDN, so open them with internet access. The running services describe themselves as JSON in the `local` profile, for example `docker run --rm --network apexbank_default curlimages/curl:8.24.0 http://loan-service:8083/v3/api-docs`. [openapi-endpoints.txt](openapi-endpoints.txt) lists those paths, which match `contracts/openapi/` exactly.

**Ledger query:**

```bash
docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env exec postgres psql -U postgres -d payment_db -c \
  "select left(transaction_id::text,8) as txn, direction, amount, left(wallet_id::text,8) as wallet from ledger_entry order by created_at, direction desc limit 20"
```

## Deviations from the original plan

"Original" means the plan, `AGENTS.md` and task prompts as first committed (`50dff7c`).

| Topic | Originally | Now | Reason |
|---|---|---|---|
| Spring Boot line | Newest line Spring Cloud AWS supports, falling back to 3.5.x | 4.0.10, with Spring Cloud 2025.1.5 and Spring Cloud AWS 4.2.2 | The rule's first choice: a supported 4.0 line existed at Phase 0. Cost: modular starters, Jackson 3, Testcontainers 2, and support ending 2026-12-31 |
| Cloud provider | The course wording names Azure services | AWS | The brief allows either, and the plan chose AWS from its first version. The report must name the AWS equivalent of each Azure service (`docs/plan.md` mapping table) |
| Simpler hosting alternative | AWS App Runner | Amazon ECS Express Mode | App Runner closed to new customers on 30 April 2026 (ADR-0001). The chosen hosting is unchanged: ECS on Fargate. Express Mode was compared and not chosen, as its presets give less control than the design needs |
| Wallet concurrency | Optimistic locking with 3 retries | Pessimistic row locks in wallet-id order, 2 s lock timeout, `409` if unavailable | Under parallel transfers from one wallet, optimistic locking refused requests the balance could cover |
| Service-to-service authentication | Forward the user's JWT | identity-service issues 5-minute service tokens (ADR-0007) | The retry job has no user request, and a payment must notify a recipient who is not the caller |
| Disbursement endpoint | Also accepted a user token for that user's own wallet | Service token with `payments:disburse` only | A customer could pay themselves from the loan pool without an approved loan |
| Notification endpoint | Internal call with the forwarded token | Service token with `notifications:send` only | A customer's token must not be able to create notifications or audit records, and background calls hold no user token |
| NIC verification | A valid NIC matching the profile is verified | A NIC can be `VERIFIED` on one profile only (partial unique index) | One person must not hold several verified identities; the refusal does not reveal the other profile |
| Active loan | No other `DISBURSEMENT_PENDING` or `DISBURSED` loan | Also `SUBMITTED` and `APPROVED`, enforced by a partial unique index | Parallel applications could otherwise both be approved. With no repayment, each customer gets one loan in Phase 1 |
| Retries inside a request | Retry up to 3 times with a 3 s timeout | A retry starts only while under 1 s of the call has passed (`retry-within`) | With payment-service stopped, three attempts took 6.6 s and the gateway gave up at 5 s with a `503` |
| Disbursement retry job | A scheduled job that retries pending loans | Also retries `APPROVED` loans older than 60 s. One short transaction per loan, claimed with `FOR UPDATE SKIP LOCKED`, until none is left or 25 s have passed | Several instances must not work one loan, no lock should be held across other loans' calls, and a backlog should clear in one run |
| Notifications | An HTTP call that must not fail the business operation | Asynchronous, bounded queue, one attempt with a 2 s timeout, then logged and dropped | The customer must not wait for a notification. Loss is possible until the Phase 5 outbox |

The OpenAPI contracts changed only with approval, and the services match them.

## Open items

### Before closing Phase 1
- Take the screenshots above.
- All seven ADRs are still **Proposed**: the team rewrites and approves them.
- Phase 0 items with no evidence yet ([phase-0](../phase-0/README.md)): branch protection, AWS account security, budget alerts, Terraform state bucket, team responsibility table.

### Technical debt
- identity-service tests contain literal throwaway passwords (`DebugLoggingIT`, `IdentityApplicationIT`, `IdentityWebTest`). They protect nothing, but AGENTS.md section 3 asks for test passwords generated at run time.
- A notification, and its audit record, is lost if the call fails: Phase 1 does not meet the zero-loss target for audit data (ADR-0003).
- No job purges old `idempotency_record` rows (AGENTS.md allows one after 24 h).
- KYC document storage is a no-op (`NoOpDocumentStore`) until Phase 5.
- There is no loan repayment, so a disbursed loan stays active.
- A slow KYC check followed by a slow disbursement can exceed the gateway's 5 s. Repeating the request with the same key returns the stored loan.
- Section 4 of `docs/architecture.md` does not yet show the per-loan claim and time budget of the retry job.
- Gateway rate limits are per instance.

### Phase 2 (CI)
- **Decide the Spring Boot line first.** OSS support for 4.0 ends on **2026-12-31**, 17 days after this verification. Check which newer line Spring Cloud and Spring Cloud AWS support, and upgrade early.
- Run `./mvnw -B verify`, then Compose and `./scripts/golden-path.sh`. The script exits non-zero on failure and writes JUnit XML to `newman/`. The runner needs Docker and Node.js, and creates its own keys and `.env` with the two scripts.
- Scan the full history with Gitleaks, pinned to the same version as the pre-commit hook (v8.30.1).
- Add Dependency-Check (`failBuildOnCVSS=7`), SonarQube, Trivy and an SBOM as in `docs/plan.md`; store the NVD API key as a pipeline secret.
- Newman is pinned to 6.2.3, but `npx` does not lock its dependencies. Consider a lock file or a pinned image.
- Make the CI checks required by branch protection.

### Phase 3 (AWS)
- **Trusted proxies:** set `GATEWAY_TRUSTED_PROXIES` to the ALB subnets, or every client shares the ALB's address and one login limit.
- **Terse database errors:** set `log_error_verbosity=terse` in the RDS parameter group, as Compose does, so row values stay out of database logs. Keep `logServerErrorDetail: false` in the services.
- **LOAN_POOL hot row** (recorded as a Phase 6 item): every disbursement locks it. Consider sharded pool wallets or not locking the `SYSTEM` wallet, and include it in the load test.
- **notification-service minimum tasks:** the plan's table says 0, scaled on SQS depth. Until Phase 5 it is called over HTTP, so it needs at least 1.
- Supply secrets from Secrets Manager; the JWT key properties already accept a PEM string.
- Size database connections against maximum task counts (10 per instance by default).
- TLS between services and to RDS is not configured locally.

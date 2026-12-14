# API contracts

The files in `openapi/` are the contract (OpenAPI 3.0.3). Implementation must match them exactly; changing one requires human approval.

| File | Endpoints |
|---|---|
| `identity.yaml` | 4 |
| `customer.yaml` | 4 |
| `loan.yaml` | 3 |
| `payment.yaml` | 5 |
| `notification.yaml` | 2 |

Lint: `npx @redocly/cli lint contracts/openapi/*.yaml`

## Gateway routes

| Path | Service | JWT required |
|---|---|---|
| `POST /api/v1/auth/register`, `POST /api/v1/auth/login` | identity-service | No |
| other `/api/v1/auth/**` | identity-service | Yes |
| `/.well-known/jwks.json` | identity-service | No |
| `/api/v1/customers/**` | customer-service | Yes |
| `/api/v1/loans/**` | loan-service | Yes |
| `/api/v1/payments/**`, `/api/v1/wallets/**` | payment-service | Yes |
| `/api/v1/notifications/**` | notification-service | Yes |
| `/internal/**` | never routed, always `404` | — |

`/actuator/health/**` on the gateway needs no JWT.

Gateway behaviour on every routed request:

- Adds `X-Correlation-Id` if absent, forwards it and returns it in the response.
- Rate limits: 20 req/s per JWT `sub` (burst 40); login and register 5 req/min each per client IP. Exceeded: `429` with `Retry-After`.
- Downstream timeouts: connect 2 s, response 5 s (`503 DOWNSTREAM_UNAVAILABLE`).
- Request body limit 1 MB (`413 PAYLOAD_TOO_LARGE`).

## Authentication of internal endpoints

| Endpoint | Accepts |
|---|---|
| `POST /internal/v1/service-tokens` | HTTP Basic client credentials |
| `GET /internal/v1/customers/{customerId}` | User token for that customer |
| `POST /internal/v1/disbursements` | Service token with scope `payments:disburse` only (user token: `403`) |
| `POST /internal/v1/notifications` | Service token with scope `notifications:send` only (user token: `403`) |

Public `/api/v1/**` endpoints accept user tokens only.

## Golden path to endpoints

| # | Step | Request | Expected |
|---|---|---|---|
| 1 | Gateway health | `GET /actuator/health` (Actuator, not part of the contracts) | `200`, `UP` |
| 2 | Register and log in A and B | `POST /api/v1/auth/register`, `POST /api/v1/auth/login` | `201`, `200` |
| 3 | Profile without token | `GET /api/v1/customers/me` | `401` |
| 4 | Profiles and KYC | `PUT /api/v1/customers/me`, `POST /api/v1/customers/me/kyc` | `200`, `VERIFIED` |
| 5 | B opens wallet | `GET /api/v1/wallets/me` | `200`, balance 0.00 |
| 6 | A applies for 50,000.00 over 6 months | `POST /api/v1/loans` | `201`, `APPROVED`, `DISBURSED` |
| 7 | A's balance | `GET /api/v1/wallets/me` | `200`, 50,000.00 |
| 8 | A pays B 10,000.00, key K | `POST /api/v1/payments` | `201`, `COMPLETED` |
| 9 | Replay with K | `POST /api/v1/payments`, then `GET /api/v1/wallets/me` | `201`, same `paymentId`; 40,000.00 |
| 10 | K with a different amount | `POST /api/v1/payments` | `422 IDEMPOTENCY_KEY_REUSED` |
| 11 | A pays B 150,000.00 (new key) | `POST /api/v1/payments` | `422 INSUFFICIENT_FUNDS` |
| 12 | Balances | `GET /api/v1/wallets/me` as A and B | 40,000.00 and 10,000.00 |
| 13 | B reads A's loan | `GET /api/v1/loans/{loanId}` | `403 FORBIDDEN` |
| 14 | Notifications | `GET /api/v1/notifications/me` as A and B | `200`, expected types |
| 15 | Internal path through gateway | `GET /internal/v1/customers/{customerId}` | `404` |
| 16 | Ledger balances | `scripts/check-ledger.sh` (not an API call) | 0 unbalanced |

# ADR-0007: Authenticate service-to-service calls with short-lived service tokens

- **Status:** Proposed
- **Date:** 2026-12-10

## Context

Some internal calls happen synchronously during a customer's request and can forward the customer's JWT. Others cannot or should not: the disbursement retry job has no request, payment-service must notify a recipient who is not the caller, and notifications run asynchronously, where holding a customer's token would be an unnecessary risk.

## Decision Drivers

- Background work must authenticate without storing customer tokens
- Least privilege: a service can do only what it needs
- No hardcoded secrets
- Runs on a laptop in Phase 1 and on ECS later

## Considered Options

1. **Forwarded user token only**
2. **Service tokens** (client credentials, issued by identity-service)
3. **Mutual TLS** between services
4. **Trust the network** (no authentication on internal calls)

| | Forwarded user token | Service tokens | mTLS | Trust the network |
|---|---|---|---|---|
| Works for background jobs | No, token expires and would have to be stored | Yes | Yes | Yes |
| Per-operation permission | Customer ownership only | Scopes | Identity only, authorisation built separately | None |
| Operational effort | Low | Medium | High: certificates and rotation | None |
| If one service is compromised | Limited to current users' tokens | Limited to its scopes | Limited to its identity | Everything is open |

## Decision Outcome

Chosen: **service tokens**. A user token is forwarded only on the inline customer lookup; every disbursement (the first inline attempt included), every notification and every background call uses a service token. The disbursement endpoint accepts only a service token with `payments:disburse`: accepting the customer's own token would let any customer who can reach payment-service pay themselves from the loan pool without an approved loan. The notification endpoint accepts only a service token with `notifications:send`, so a customer cannot create their own notification or audit records. identity-service issues RS256 tokens with `sub = svc:<clientId>`, a `scope` list and a 5-minute lifetime. loan-service may disburse and send notifications; payment-service may only send notifications. Public `/api/v1` endpoints reject service tokens, and internal paths are not routed by the gateway.

## Consequences

- Client secrets must be managed: git-ignored `.env` locally, Secrets Manager in the cloud (see [ADR-0005](0005-secrets-manager-and-iam-task-roles.md)).
- A leaked loan-service secret allows disbursements to any customer until it is rotated, because the scope is not tied to one loan. Network isolation and audit records limit and reveal this.
- identity-service becomes a dependency of background work. Cached tokens cover only short outages.
- Idempotency for disbursements is scoped to the customer, not the caller, and the loan is looked up before posting, so a retry cannot pay twice.
- Basic credentials travel unencrypted on the local network; TLS between services is a later hardening step, where mTLS can be reconsidered.

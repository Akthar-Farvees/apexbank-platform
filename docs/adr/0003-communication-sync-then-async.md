# ADR-0003: Synchronous REST first, then transactional outbox with SNS and SQS

- **Status:** Proposed
- **Date:** 2026-12-10

## Context

A loan approval must lead to exactly one disbursement and to notifications. Direct calls tie up resources while waiting, and a slow service can spread failure to its callers, which is how the monolith fails under spikes.

## Decision Drivers

- Never lose or duplicate money movement
- Sub-second latency on the payment path
- Absorb salary-day bursts
- Keep Phase 1 small enough to run and test on one laptop

## Considered Options

1. **Synchronous REST only**
2. **Synchronous REST in Phase 1, outbox with SNS/SQS in Phase 5**
3. **Asynchronous messaging from the start**

| | REST only | REST then messaging | Messaging from start |
|---|---|---|---|
| Phase 1 effort | Low | Low | High (broker, outbox, consumers) |
| Spike absorption | None | From Phase 5 | Yes |
| Failure coupling | Remains | Removed in Phase 5 for loans and notifications | Low |
| Rework | None | Replace publisher implementations | None |

## Decision Outcome

Chosen: **option 2**.

**Phase 1:** `RestClient` calls with timeouts, Resilience4j retry and circuit breaker. Retries apply only to idempotent calls or calls with an `Idempotency-Key`. Disbursement uses the key `loan-<loanId>`, and a failed one is left `DISBURSEMENT_PENDING`. A job runs every 30 seconds and retries those, plus loans still `APPROVED` whose `updated_at` is older than 60 seconds (loan-service stopped before recording the result). The shared key prevents a double payment.

**Phase 5:** loan-service writes the loan and an outbox row in one transaction; a relay publishes to SNS, which fans out to SQS queues with dead-letter queues. Consumers record event IDs in an inbox table, because delivery is at least once. `LoanEventPublisher` and `PaymentEventPublisher` are the seams that make this a swap.

**Why P2P payments stay synchronous:** the payer needs an immediate answer (completed or insufficient funds), and the whole transfer is one local transaction in payment-service. A queue would add latency and a pending state without removing a dependency. Only the follow-up notifications become events.

## Consequences

- Until Phase 5, a slow payment-service or notification-service still affects loan-service, limited by timeouts and the circuit breaker.
- Until Phase 5, a notification or its audit record can be lost if the call fails after the payment commits. Phase 1 does not meet the zero-loss target for audit data.
- The Phase 5 transactional outbox removes the crash gap between commit and disbursement entirely: the event is saved in the same transaction as the approval.
- The scheduled job has no customer token, so it authenticates with a service token (see [ADR-0007](0007-service-to-service-authentication.md)).
- Phase 5 introduces eventual consistency: a loan can be approved shortly before the money appears.

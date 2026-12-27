# FinOps

## Budget

`apexbank-monthly`, 25 USD a month ([`budget.tf`](../../infra/bootstrap/budget.tf)). Email alerts at 40% and 80% of
actual cost and at 100% of forecast cost. Credits are excluded; otherwise they would cancel the cost and no alert
would fire.

## Running cost

An estimated **0.11 USD per hour** while the environment is up.

## Cost rules

- Destroy `infra/main` after each session. `infra/bootstrap` stays.
- Fargate Spot.
- Small tasks: 0.25 vCPU and 1 GB.
- A NAT instance (fck-nat) instead of a NAT gateway.
- Logs are kept for 7 days.
- Custom metrics come from a fixed allow-list, because each one costs money.
- Autoscaling stops at 3 tasks.

## Unit cost

About **0.0004 USD per 1,000 light requests**: 0.11 USD per hour divided by 79 requests a second
([load test](../observability/README.md#load-test)).

This is a **lower bound**. The request was a public key lookup with no database query, so a payment costs more. Idle
hours and costs that grow with traffic are not counted.

## Production options (not deployed)

- On-demand Fargate for the minimum tasks, Spot only for extra ones.
- Compute Savings Plans for the steady load.
- ARM (Graviton) tasks.
- NAT gateways in each zone and a Multi-AZ database: they cost more and remove single points of failure.
- Longer log retention by export to S3.

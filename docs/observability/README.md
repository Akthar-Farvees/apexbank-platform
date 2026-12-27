# Observability

Terraform: [`observability.tf`](../../infra/main/observability.tf) and
[`autoscaling.tf`](../../infra/main/autoscaling.tf).

## Metrics

All six services send a few metrics every minute, namespace `ApexBank`, dimension `application`
([AGENTS.md 7.8](../../AGENTS.md)): heap used, GC pauses, live threads, process CPU, request count and p95 latency
(the last two also by `outcome`). ECS adds CPU and memory per service (`AWS/ECS`).

## Dashboard `apexbank-overview`

| Widget | Shows |
|---|---|
| Heap used (bytes) | the six services |
| Process CPU (0-1) | the six services |
| Gateway requests by outcome | success, client error, server error |
| Gateway p95 latency (ms) | successful requests |
| ECS CPU % (gateway, identity) | the two services that autoscale |

## Alarms

Both send ALARM and OK to the SNS topic `apexbank-alerts` (email). No data counts as OK.

| Alarm | Fires when, over 5 minutes |
|---|---|
| `apexbank-gateway-5xx` | the gateway returns more than 5 server errors |
| `apexbank-payment-memory` | payment-service average memory is above 85% |

## Log searches

Saved in CloudWatch Logs Insights, folder `apexbank/`, on the log group `/ecs/apexbank`:

- `errors-by-service`: number of `ERROR` lines per service.
- `last-20-errors`: the newest 20 `ERROR` lines.
- `failed-logins-per-5min`: identity-service's "Login failed, wrong password" and "Login refused, account locked".

## Autoscaling

api-gateway and identity-service: 1 to 3 tasks, target 50% average CPU, 60 s cooldown both ways.

## Load test

26 December 2026, 20:48:04 to 20:58:06 UTC. It ran [`tests/load/spike.js`](../../tests/load/README.md) with its default
5-minute stages replaced on the command line, for 10 minutes:

```bash
docker run --rm -i -e BASE_URL=https://<your-cloudfront-name>.cloudfront.net grafana/k6:2.0.0 run \
  --stage 1m:30 --stage 8m:30 --stage 1m:0 - < tests/load/spike.js
```

| Result | Value |
|---|---|
| Requests | 47,495 (79 a second) |
| Errors | 0 |
| p95 latency | 435 ms |
| api-gateway tasks | 1 to 2 at 20:54:03, back to 1 at 21:15:49 |
| identity-service tasks | stayed at 1 |

What this does **not** show:

- It called the light, public JWKS endpoint. It is **not a payment test**.
- The alarms' ALARM (red) state was **not tested**.

## Design only (not built)

Tracing with X-Ray and CloudWatch Application Signals (ADOT Java agent).

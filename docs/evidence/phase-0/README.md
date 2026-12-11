# Phase 0 evidence

## Documents

- [Architecture Decision Records](../../adr/README.md): [0001](../../adr/0001-hosting-ecs-fargate.md), [0002](../../adr/0002-database-per-service.md), [0003](../../adr/0003-communication-sync-then-async.md), [0004](../../adr/0004-infrastructure-as-code-terraform.md), [0005](../../adr/0005-secrets-manager-and-iam-task-roles.md), [0006](../../adr/0006-jwt-rs256-with-jwks.md), [0007](../../adr/0007-service-to-service-authentication.md) (all Proposed)
- API contracts: [identity](../../../contracts/openapi/identity.yaml), [customer](../../../contracts/openapi/customer.yaml), [loan](../../../contracts/openapi/loan.yaml), [payment](../../../contracts/openapi/payment.yaml), [notification](../../../contracts/openapi/notification.yaml); [route table and golden path](../../../contracts/README.md)
- [Architecture overview](../../architecture.md)

## Screenshots to take

Hide account IDs, email addresses and any key material before committing.

| # | Screenshot | Status |
|---|---|---|
| 1 | Saved `protect-main` ruleset | To retake: the [existing image](screencapture-github-Akthar-Farvees-apexbank-platform-settings-rules-new-2026-12-09-16_28_18.png) shows the form before saving |
| 2 | Root user MFA enabled | To take |
| 3 | IAM Identity Center users and groups | To take |
| 4 | AWS Budget with 50/80/100% actual and 100% forecast alerts | To take |
| 5 | A budget alert received in email | To take |
| 6 | Cost Anomaly Detection monitor | To take |
| 7 | Activated cost-allocation tags | To take |
| 8 | Terraform state bucket (versioning, encryption, public access block) | To take |
| 9 | `./mvnw -B verify` showing `BUILD SUCCESS` | To take |

Also record here the team responsibility table.

| Area | Rubric criterion | Owner |
|---|---|---|
| Services and architecture | 1 | |
| CI/CD pipeline | 2 | |
| Security, IAM, secrets | 3 | |
| Data and DR | 4 | |
| Observability, FinOps, report | 5 | |

# Architecture Decision Records

Drafts in MADR format. All are **Proposed** until the team rewrites and approves them.

| ADR | Decision | Status |
|---|---|---|
| [0001](0001-hosting-ecs-fargate.md) | Host on Amazon ECS with AWS Fargate | Proposed |
| [0002](0002-database-per-service.md) | One database per service on RDS for PostgreSQL | Proposed |
| [0003](0003-communication-sync-then-async.md) | Synchronous REST first, then outbox with SNS/SQS | Proposed |
| [0004](0004-infrastructure-as-code-terraform.md) | Infrastructure as code with Terraform | Proposed |
| [0005](0005-secrets-manager-and-iam-task-roles.md) | AWS Secrets Manager with IAM task roles | Proposed |
| [0006](0006-jwt-rs256-with-jwks.md) | RS256 JWTs with a JWKS endpoint | Proposed |
| [0007](0007-service-to-service-authentication.md) | Service tokens (client credentials) between services | Proposed |
| [0008](0008-aws-deployment-target.md) | AWS deployment target and account limits | Proposed |

Scenario problems the ADRs refer to: 3,000% traffic spikes, thread and connection-pool exhaustion, RPO 0 within a region, 99.99% availability, sub-second payment latency, and no hardcoded secrets.

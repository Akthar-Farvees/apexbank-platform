# infra/main

The whole environment: network, database, secrets, ECS, load balancer and CloudFront (Tasks 3.2 to 3.5,
[phase-3.md](../../docs/agent-prompts/phase-3.md)). So far: network, security
groups and database (Task 3.2). Rules:
[AGENTS.md Section 15](../../AGENTS.md).

State is kept in the S3 bucket made by [`../bootstrap`](../bootstrap/README.md). Put its name into `backend.tf` before
the first `terraform init`.

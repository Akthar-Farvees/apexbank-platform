# Agent Prompt — Phase 3 (AWS deployment)

Give the agent one task at a time. Rules: `AGENTS.md`, above all Section 15. Keep it as simple as possible. The agent
writes the code; **the human runs everything that touches AWS**.

- [ ] **3.1 Terraform basics** · `feat/p3-tf-basics`
  Done when: the S3 state bucket exists and ONE GitHub OIDC role can be assumed from `main` only.
- [ ] **3.2 Network and database** · `feat/p3-network-db`
  Done when: a small VPC (2 AZs), one NAT instance and one small private Single-AZ RDS PostgreSQL are up.
- [ ] **3.3 Secrets** · `feat/p3-secrets`
  Done when: each service reads its database credentials (identity-service also the JWT signing key) from Secrets
  Manager with its own IAM task role; nothing is hardcoded.
- [ ] **3.4 Run the app** · `feat/p3-ecs`
  Done when: the existing public GHCR images (no ECR) run on ECS Fargate (Spot, small tasks) with Service Connect,
  behind an internet-facing ALB that accepts only CloudFront, and the app answers over HTTPS on the CloudFront URL.
- [ ] **3.5 Auto-deploy and proof** · `feat/p3-deploy`
  Done when: after CI passes on `main`, an approval in a GitHub environment deploys to ECS (circuit-breaker rollback);
  the golden path passes against the AWS URL; screenshots are in `docs/evidence/phase-3/`.

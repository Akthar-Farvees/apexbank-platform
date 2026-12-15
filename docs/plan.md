# ApexBank Cloud Modernization – Phase-wise Implementation Plan

Oct 25, 2026 · @Akthar Farvees

## Project overview

We will rebuild ApexBank's micro-lending and P2P payment monolith as six Spring Boot microservices on Amazon ECS with AWS Fargate, delivered in eight phases (0 to 7) where every phase ends with a working, demoable system. Each phase adds one rubric area on top of the last, so by Phase 7 all five evaluation criteria have built evidence, not just written claims.

**Cloud choice.** The brief allows Azure or AWS; this plan uses AWS. The rubric wording names Azure services (Container Apps, Key Vault, Application Insights), so the report must name the AWS equivalent of each one explicitly. The mapping table in *Technology stack and key decisions* does this; copy it into the report.

**The "always working" rule.** One end-to-end scenario, the *golden path*, must pass at the end of every phase before the next phase starts:

1. Customer registers and logs in (receives a JWT).
2. Customer applies for a micro-loan; the loan is scored and approved.
3. The approved amount is disbursed into the customer's wallet.
4. Customer sends a P2P payment to a second customer.
5. Both customers are notified and an audit record is written.

The golden path starts as a Postman/Newman collection run by hand (Phase 1), becomes an automated integration test in CI (Phase 2), and a post-deployment smoke test against AWS (Phase 3 onwards). A phase is *done* only when its exit checklist is fully ticked and the golden path is green.

**Phases at a glance**

1. **Phase 0 – Foundations:** repo, team roles, design decisions, AWS account and budget guardrails.
2. **Phase 1 – Core microservices (local):** six services, database per service, JWT, golden path on Docker Compose.
3. **Phase 2 – DevSecOps CI:** Maven build, tests, SonarQube, OWASP Dependency-Check, Docker build, Trivy, push to registry.
4. **Phase 3 – AWS deployment and secrets:** Terraform infrastructure, AWS Secrets Manager, IAM task roles, automated CD with approvals.
5. **Phase 4 – Security hardening:** private subnets, VPC endpoints, least-privilege IAM, KMS encryption, Shared Responsibility mapping.
6. **Phase 5 – Data and resilience:** SNS/SQS decoupling, transactional outbox, S3 storage classes, Multi-AZ and cross-region DR.
7. **Phase 6 – Observability and FinOps:** CloudWatch Application Signals with JVM metrics, alarms, autoscaling under a 3,000% spike, AWS Budgets.
8. **Phase 7 – Validation and submission:** DR drill, evidence pack, report and demo.

**How to read each phase.** Every phase has the same parts: *Goal*, *Build* (ordered tasks), *Exit criteria* (tick-boxes), *Evidence to capture* (screenshots and artifacts for the report) and *Rubric criteria advanced*. Capture evidence as you go; rebuilding it at the end is where most teams lose marks.

## Target architecture

Six Spring Boot services run as Amazon ECS services on AWS Fargate in private subnets across three Availability Zones; only the Application Load Balancer accepts internet traffic, and every database, queue, bucket and secret is reached through VPC endpoints using each service's own IAM task role.

&#91;embedded content: Target architecture · 6 services, 4 data services, delivery and operations\]

Requests flow top to bottom: customer, Route 53 and the load balancer with AWS WAF, the gateway, then the owning service. Loan approvals reach payment-service and notification-service through SNS and SQS rather than direct calls, which is what absorbs salary-day spikes. GitHub Actions delivers scanned images through ECR; CloudWatch and AWS Budgets watch everything.

## Technology stack and key decisions

Every choice below is serverless or managed, so the team spends its time on the application and the pipeline rather than patching EC2 instances. The *Why* column is the rationale the rubric asks for; reuse it in the report.

| Area | Choice | Why (rubric rationale) |
| --- | --- | --- |
| Language / runtime | Java 21 LTS | Virtual threads directly address the monolith's thread-exhaustion failure under spikes |
| Framework | Spring Boot (latest version supported by Spring Cloud AWS 3.x) | Standard for Java REST microservices; Spring Cloud AWS starters for Secrets Manager and SQS |
| Edge routing | Application Load Balancer + Spring Cloud Gateway (own container) | ALB terminates TLS; the gateway does central JWT checks, rate limiting, routing. Amazon API Gateway named as the production alternative |
| Build | Maven multi-module monorepo, one parent POM | Rubric names Maven; one pipeline builds all services |
| Hosting | Amazon ECS on AWS Fargate | Serverless containers: no servers or cluster nodes to patch, per-service auto scaling, built-in blue/green deployments |
| Service-to-service | ECS Service Connect | Service discovery and connection metrics without a service mesh to run |
| Registry | Amazon ECR | Private images with scan on push; pulled by the task execution role (no registry password) |
| Database | Amazon RDS for PostgreSQL, one database per service | Managed backups, point-in-time restore, Multi-AZ synchronous standby (RPO 0) |
| Messaging | Amazon SNS topics fanning out to Amazon SQS queues | Decouples loan approval from disbursement; absorbs spikes; dead-letter queues |
| Object storage | Amazon S3 with lifecycle rules and Object Lock | Standard / Standard-IA / Glacier tiering for KYC documents, statements, audit logs |
| Secrets and keys | AWS Secrets Manager + AWS KMS + IAM task roles | No secrets in code, properties files, images or pipeline variables |
| Infrastructure as code | Terraform (state in S3 with locking) | Repeatable environments, `terraform plan` reviewed in pull requests. AWS CDK in Java is a valid alternative |
| CI/CD | GitHub Actions with OIDC federation to an IAM role | No long-lived AWS access keys stored in GitHub |
| Code security | SonarQube (SonarQube Cloud free for public repos, or self-hosted Community edition) | Static analysis and quality gate that blocks merges |
| Dependency and image security | OWASP Dependency-Check, Trivy, Gitleaks, Amazon Inspector | Known-CVE checks on libraries and images; secret scanning on every push |
| Observability | AWS Distro for OpenTelemetry (ADOT) Java agent, CloudWatch Application Signals, X-Ray, Container Insights | Codeless tracing plus JVM heap, GC and thread metrics |
| Load testing | k6 | Scriptable 3,000% spike test, runnable from a laptop or a workflow |
| Region | ap-south-1 (Mumbai) primary, ap-southeast-1 (Singapore) for DR | Lowest latency to Sri Lanka; both have three Availability Zones |

**Brief and rubric terms mapped to AWS** (put this table in the report so markers see each requirement met)

| Brief / rubric names | AWS equivalent in this plan |
| --- | --- |
| Azure Container Apps / Azure App Service | Amazon ECS on AWS Fargate (Amazon ECS Express Mode as the simpler alternative) |
| IaaS VMs | Amazon EC2 |
| Azure Key Vault | AWS Secrets Manager (secrets) + AWS KMS (keys) |
| GitHub Actions / Azure DevOps | GitHub Actions with OIDC to AWS IAM |
| Azure Application Insights | CloudWatch Application Signals + AWS X-Ray via the ADOT Java agent |
| Log Analytics | CloudWatch Logs and Logs Insights |
| Azure RBAC / Entra ID | IAM roles and policies, IAM Identity Center |
| Blob Hot / Cool / Archive | S3 Standard / Standard-IA / Glacier Flexible Retrieval or Deep Archive |
| Queues (Azure Service Bus) | Amazon SNS + Amazon SQS |
| Azure budgets and cost alerts | AWS Budgets, Cost Anomaly Detection, Cost Explorer |

**Service decomposition.** The monolith splits along business capabilities (bounded contexts), each owning its data:

| Service | Owns | Main APIs / events |
| --- | --- | --- |
| api-gateway | Routing rules, rate limits | Single entry point behind the ALB; validates JWT |
| identity-service | Users, credentials, roles | `POST /auth/register`, `POST /auth/login`, `GET /.well-known/jwks.json` |
| customer-service | Customer profile, KYC status | `GET/PUT /customers/{id}`, KYC document upload to S3 |
| loan-service | Loan applications, scoring, decisions | `POST /loans`, `GET /loans/{id}`; publishes `LoanApproved` |
| payment-service | Wallets, double-entry ledger, transfers | `POST /payments` (idempotency key), `GET /wallets/{id}`; consumes `LoanApproved`, publishes `PaymentCompleted` |
| notification-service | Notification log, audit archive | Consumes all events; writes statements and audit records to S3 |

The payment path (gateway, identity, payment) is the hot path during salary days and festivals, so it gets its own scaling rules; notification-service can scale to zero because it is asynchronous.

## Phase 0 – Foundations and design decisions

**Goal:** everyone agrees on what is being built, the repo skeleton compiles, and AWS spending is capped before a single resource exists.

**Build**

1. Assign owners per area (for example: services, pipeline, AWS/IaC, security, data/DR, observability/report). Every rubric criterion should have one named owner.
2. Create a GitHub repository (public if you want free SonarQube Cloud) with `main` protected: pull requests required, at least one review, status checks required.
3. Create the Maven multi-module skeleton: parent `pom.xml`, a `common` module (DTOs, error model, security helpers) and one empty module per service. `mvn verify` must pass.
4. Write Architecture Decision Records (ADRs) in `docs/adr/`: one page each for ECS Fargate vs ECS Express Mode vs EC2, database per service, synchronous vs asynchronous calls, Terraform, and Secrets Manager with IAM task roles. These become report material for criterion 1.
5. Write the API contracts (OpenAPI) for the golden path endpoints before writing code, so services can be built in parallel.
6. Open the AWS account. New accounts get $100 in credits at sign-up and can earn up to $100 more; the Free plan lasts up to 6 months and does not include every service, so pick the Paid plan (credits still apply) and rely on the budget guardrails below. If OUSL provides AWS Academy Learner Lab instead, check its limits first: it restricts creating IAM roles, which Phase 3 needs.
7. Secure the account: MFA on the root user and never use it again; create team users in IAM Identity Center; no long-lived IAM access keys anywhere.
8. Create an AWS Budget (for example $25/month) with alerts at 50%, 80% and 100% of actual spend and at 100% of forecast, to every team member's email; turn on Cost Anomaly Detection. Agree on tags `project`, `env`, `service`, `owner` and activate them as cost-allocation tags.
9. Bootstrap Terraform remote state: an S3 bucket (versioned, encrypted, public access blocked) with state locking.
10. Add `.gitignore`, `.editorconfig`, a pull request template with a security checklist, and a `README` with how to run locally.

**Exit criteria**

- [ ] Repo with branch protection; `mvn verify` green on the empty skeleton
- [ ] Five ADRs merged
- [ ] OpenAPI contracts for the golden path merged
- [ ] AWS account secured (root MFA, Identity Center users), budget alerts firing to a test email
- [ ] Terraform state bucket created

**Evidence to capture:** ADRs, budget and anomaly detection screenshots, branch protection screenshot, team responsibility table.

**Rubric criteria advanced:** 1 (architecture rationale), 3 (account security baseline), 5 (budget alerts from day one).

## Phase 1 – Core microservices running locally

**Goal:** the full golden path works on one laptop with `docker compose up`, with no secrets committed anywhere.

**Build**

1. **identity-service:** register and login with BCrypt password hashing; issue RS256 JWTs with a `kid` header; expose the public key at `/.well-known/jwks.json`. The private key is read from a property (`jwt.private-key`) that comes from an environment variable locally and from AWS Secrets Manager in Phase 3.
2. **api-gateway:** Spring Cloud Gateway routes `/auth/**`, `/customers/**`, `/loans/**`, `/payments/**`; validates JWTs against the JWKS endpoint; adds a correlation ID header; simple per-user rate limit.
3. **customer-service:** profile CRUD and KYC status. Each service validates the JWT again (defence in depth) using Spring Security resource server.
4. **loan-service:** `POST /loans` applies a transparent scoring rule (for example, amount within a limit based on KYC status and repayment history) and stores the decision. For now it calls payment-service's disbursement endpoint synchronously, wrapped in a Resilience4j retry and circuit breaker. Phase 5 replaces this with an event.
5. **payment-service:** wallets plus a double-entry ledger table (every transfer writes a debit and a credit in one transaction). `POST /payments` requires an `Idempotency-Key` header so a retried request never pays twice. Lock the wallet rows pessimistically, in wallet-id order, while changing balances.
6. **notification-service:** receives a REST callback for now and logs notifications and audit entries.
7. **Data:** one PostgreSQL container locally with a separate database and database user per service; schema managed by Flyway migrations in each service.
8. **Performance baseline built in from the start:** `spring.threads.virtual.enabled=true`, HikariCP pool sized deliberately (for example 10 per replica), container-aware JVM flags (`-XX:MaxRAMPercentage=75`).
9. **Health:** Spring Boot Actuator `liveness` and `readiness` endpoints on every service (ECS container health checks and ALB target group health checks use them in Phase 3).
10. **Containers:** one multi-stage `Dockerfile` per service: Maven build stage, then a slim JRE base image, running as a non-root user.
11. **Tests:** unit tests for scoring and ledger logic; Testcontainers integration tests for repositories; a Postman/Newman collection for the golden path.
12. **Config:** `application.yml` contains only placeholders such as `${DB_PASSWORD}`; local values live in an untracked `.env` file, with a committed `.env.example`.

**Exit criteria**

- [ ] `docker compose up` starts all six services and PostgreSQL
- [ ] Newman golden path passes, including a repeated payment with the same idempotency key that is charged only once
- [ ] A request without a valid JWT is rejected at the gateway and at the service
- [ ] `git grep` for passwords and keys returns nothing; `.env` is ignored
- [ ] Unit and integration tests pass with `mvn verify`

**Evidence to capture:** service decomposition diagram, OpenAPI pages (the services' `/v3/api-docs` JSON, and the contracts rendered by `scripts/docs-preview.sh` with the Redocly CLI), Newman run output, ledger table screenshot showing balanced debits and credits.

**Rubric criteria advanced:** 1 (decomposition into Spring Boot REST APIs), 3 (no hardcoded secrets, JWT).

## Phase 2 – DevSecOps CI pipeline

**Goal:** no code reaches the `main` branch, and no image reaches a registry, unless it compiles, passes tests, passes SonarQube's quality gate and has no high or critical vulnerabilities.

**Build** – one GitHub Actions workflow (`ci.yml`) on every pull request and push to `main`, with these stages in order; any failure stops the run:

1. **Secret scan:** Gitleaks over the commit range. Catches a key before it is ever merged.
2. **Build and unit test:** `mvn -B verify` on Java 21 with dependency caching; JaCoCo coverage report per module.
3. **Static code security (SAST):** SonarQube scan of all modules, then wait for the quality gate. Set the gate to fail on any new vulnerability, any new blocker or critical bug, security hotspots not reviewed, and new-code coverage below an agreed level (for example 70%).
4. **Dependency check (SCA):** OWASP Dependency-Check Maven plugin with `failBuildOnCVSS=7`; the NVD API key is a GitHub Actions secret (a pipeline secret, never an application secret).
5. **Integration test:** start the stack with Docker Compose on the runner and run the Newman golden path. This is the "always working" check, now automated.
6. **Container build:** build each service image with Docker Buildx, tagged with the commit SHA (never `latest`).
7. **Image scan:** Trivy on each image with `severity: CRITICAL,HIGH`, `exit-code: 1`, `ignore-unfixed: true`; upload results as SARIF to GitHub's Security tab. Also run Trivy in config mode over the Dockerfiles (and later the Terraform files) for misconfigurations.
8. **SBOM:** generate a CycloneDX software bill of materials per image and attach it as a workflow artifact.
9. **Publish:** only on `main` and only after stages 1 to 8 pass, push images to GitHub Container Registry for now. Phase 3 switches the target to Amazon ECR.

**Pipeline hardening (easy marks):** set `permissions:` to the minimum per job, pin third-party actions to a commit SHA, enable Dependabot for Maven, Docker and Actions, and require the CI workflow as a branch protection status check.

**Exit criteria**

- [ ] A pull request with a deliberately vulnerable dependency fails at Dependency-Check or Trivy
- [ ] A pull request with a hardcoded fake secret fails at Gitleaks
- [ ] A pull request that drops coverage or adds a Sonar vulnerability fails the quality gate
- [ ] A clean pull request passes all stages and, once merged, publishes SHA-tagged images
- [ ] Golden path still green, now inside CI

**Evidence to capture:** workflow run graph, SonarQube dashboard and quality gate, Trivy SARIF in the Security tab, the three deliberately failed pull requests (these prove the gates work), SBOM file.

**Rubric criteria advanced:** 2 (Maven build, SonarQube, Trivy/OWASP), 3 (secret scanning).

## Phase 3 – AWS infrastructure, Secrets Manager and automated deployment

**Goal:** a merge to `main` deploys the system to AWS with no manual console steps, every service reads its database credentials and the JWT signing key from AWS Secrets Manager through its own IAM task role, and the golden path passes against the live URL.

**Build – infrastructure as code (Terraform, in `infra/`)**

1. Modules for: VPC across three Availability Zones (public subnets for the ALB, private subnets for tasks, isolated subnets for the database), Application Load Balancer, ECS cluster, ECR repositories (scan on push, immutable tags), RDS for PostgreSQL, KMS keys, Secrets Manager secrets, CloudWatch log groups, one IAM task role per service plus a shared task execution role, and one ECS service per app.
2. The VPC and subnet layout is built here, not later: moving running services into different subnets means recreating them.
3. Exposure: only the ALB is internet-facing and forwards only to `api-gateway`. All other services run in private subnets with no public IP and are reached through ECS Service Connect.
4. Health checks: ALB target group health check and ECS container health checks on the Actuator endpoints from Phase 1.
5. Starting scale parameters (tuned in Phase 6), using ECS Service Auto Scaling across three AZs:

| Service | Min tasks | Max tasks | Scaling policy | Fargate task size |
| --- | --- | --- | --- | --- |
| api-gateway | 2 | 20 | Target tracking: ALB requests per target, plus CPU 60% | 0.5 vCPU / 1 GB |
| payment-service | 2 | 30 | Target tracking: CPU 50% | 0.5 vCPU / 1 GB |
| identity-service | 1 | 10 | Target tracking: CPU 60% | 0.5 vCPU / 1 GB |
| loan-service | 1 | 10 | Target tracking: CPU 60% | 0.5 vCPU / 1 GB |
| customer-service | 1 | 5 | Target tracking: CPU 60% | 0.5 vCPU / 1 GB |
| notification-service | 0 | 10 | Step scaling on SQS queue depth (Phase 5) | 0.25 vCPU / 0.5 GB |

Minimum 2 on the payment path keeps one task in each of two AZs and avoids cold starts; while developing, drop minimums to 0 or 1 to save credit.

**Build – secrets (deliverable 3)**

1. RDS manages the master password in Secrets Manager. A one-off bootstrap job creates one database user per service and stores each as a secret, for example `apexbank/payment/db` holding `spring.datasource.username` and `spring.datasource.password`. An RSA key pair for JWT signing goes into `apexbank/identity/jwt`. Nothing is printed, committed or stored in GitHub; all secrets are encrypted with a customer-managed KMS key.
2. Each service's IAM task role may call `secretsmanager:GetSecretValue` on its own secret ARN only, plus `kms:Decrypt` on that key, so payment-service cannot read loan-service's password.
3. In each service add `spring-cloud-aws-starter-secrets-manager` and set `spring.config.import: aws-secretsmanager:apexbank/payment/db`. The secret's JSON keys become Spring properties at startup, so `application.yml` keeps no credentials at all.
4. The AWS SDK's default credential chain picks up the task role's temporary credentials from the ECS container credentials endpoint; there is no access key anywhere. Locally, the same code uses the developer's Identity Center session (`aws sso login`) or the `.env` fallback.
5. Rotation: turn on Secrets Manager rotation for the database secrets and make services reload credentials on authentication failure (or use the AWS Secrets Manager JDBC library). For JWT keys, add a new key with a new `kid`, publish both public keys in JWKS, switch signing, retire the old key after token expiry.
6. Stronger option worth describing in the report: keep the JWT private key inside an asymmetric AWS KMS key and call KMS `Sign`, so the private key never leaves KMS.
7. Why fetch from Java rather than ECS environment-variable injection: the rubric asks how the microservice fetches secrets, and fetching at runtime supports rotation without redeploying. Mention ECS `secrets` injection as the simpler alternative.

**Build – CD workflow (`cd.yml`)**

1. GitHub authenticates to AWS with OpenID Connect: an IAM role trusts only this repository (and, for production, only the `prod` environment). No AWS access keys are stored in GitHub.
2. Two roles: the infra role (Terraform apply on this project's resources) and the app deploy role (push to ECR, update ECS services, `iam:PassRole` for the task roles only).
3. On pull requests touching `infra/`: run `terraform fmt`, `terraform validate`, Trivy config scan and `terraform plan`, and post the plan as a PR comment.
4. On merge to `main`, after CI passes: push the scanned images to ECR, register new task definitions, and deploy with ECS built-in blue/green: the new (green) tasks start beside the old ones, Newman runs the smoke test against the ALB test listener, then traffic shifts. The deployment circuit breaker and a CloudWatch alarm on 5xx errors roll back automatically.
5. Production promotion uses a GitHub Environment with required reviewers, giving an auditable manual approval gate.

**Exit criteria**

- [ ] `terraform apply` into an empty region builds everything in one run
- [ ] Merge to `main` deploys with no manual console steps
- [ ] Golden path passes against the public ALB URL
- [ ] Removing a service's `GetSecretValue` permission makes that service fail to start (proves secrets really come from Secrets Manager)
- [ ] A deliberately broken build never receives production traffic

**Evidence to capture:** Terraform files and plan output, VPC and ECS console views, Secrets Manager list (names only) and the task role policies, application properties showing no credentials, CD run with approval gate, blue/green deployment history.

**Rubric criteria advanced:** 1 (ECS Fargate with explicit scaling parameters), 2 (automated AWS deployment), 3 (Secrets Manager, IAM task roles, KMS).

## Phase 4 – Security hardening, IAM and Shared Responsibility

**Goal:** the only thing reachable from the internet is the load balancer over HTTPS; every identity has the least privilege it needs; all data is encrypted in transit and at rest; and the team can state exactly which security duties are AWS's and which are ApexBank's.

**Build – network and container isolation**

1. Security groups chained by reference: internet to ALB on 443 only; ALB to api-gateway only; gateway to the internal services only; services to RDS on 5432 only. No security group allows `0.0.0.0/0` except the ALB's HTTPS listener.
2. Tasks run in private subnets with public IP assignment disabled; RDS sits in isolated subnets with public access off.
3. VPC endpoints so tasks reach AWS services without the internet: interface endpoints for ECR (API and Docker), Secrets Manager, KMS, SQS, SNS, CloudWatch Logs and STS, and a gateway endpoint for S3. Endpoint policies restrict them to this account's resources.
4. AWS WAF on the ALB (or on CloudFront in front of it) with AWS managed rule groups and a rate-based rule per client IP.
5. Images: slim or distroless JRE base, non-root user, no build tools, read-only root filesystem where the app allows, CPU and memory limits on every task. ECR tags immutable; Amazon Inspector enhanced scanning re-checks images as new CVEs appear.
6. Production profile (document, optional to deploy): AWS Shield Advanced, TLS between services with ECS Service Connect and AWS Private CA.

**Build – identity and IAM (least privilege)**

| Identity | Permissions | Scope |
| --- | --- | --- |
| Each service task role | `secretsmanager:GetSecretValue`, `kms:Decrypt` | Only its own secret and key |
| Shared task execution role | Pull images, write logs | This project's ECR repositories and log groups |
| loan-service, payment-service task roles | `sns:Publish` | Their own topic |
| payment-service, notification-service task roles | `sqs:ReceiveMessage`, `sqs:DeleteMessage` | Their own queue |
| notification-service task role | `s3:PutObject` | Audit and statements prefixes only |
| customer-service task role | `s3:PutObject`, `s3:GetObject` | KYC prefix only |
| GitHub app-deploy role (OIDC) | ECR push, ECS update, `iam:PassRole` | This project's repositories, services and task roles |
| Developers (Identity Center group) | Power-user permission set | Dev account or region only |
| Lecturers / markers (Identity Center group) | Read-only permission set | Whole project |

Nobody, human or service, uses the root user or `AdministratorAccess` for day-to-day work. Run IAM Access Analyzer to find unused or externally shared permissions and record the result.

**Build – encryption and application security**

1. In transit: ALB HTTPS listener with an ACM certificate and a TLS 1.2+ security policy, HTTP redirected to HTTPS; RDS parameter `rds.force_ssl=1` and JDBC `sslmode=verify-full` with the RDS CA bundle.
2. At rest: customer-managed KMS keys for RDS, S3 (SSE-KMS with bucket keys), SQS, SNS, Secrets Manager and CloudWatch Logs, with key rotation enabled and key policies limited to the roles that need them.
3. Application: BCrypt for passwords, Bean Validation on every request body, ownership checks so a customer can only read their own wallet and loans (prevents broken object-level authorisation), and masking of account numbers and phone numbers in logs.
4. Governance and detection: CloudTrail in all regions to an Object Lock S3 bucket; AWS Config rules; Security Hub with the AWS Foundational Security Best Practices standard (record the score); GuardDuty threat detection; S3 Block Public Access at account level.

**Shared Responsibility Model – where each duty sits**

| Layer | Amazon EC2 (the old way) | ECS on Fargate + managed services (our design) |
| --- | --- | --- |
| Physical datacentre, network, hosts | AWS | AWS |
| Operating system patching | ApexBank | AWS |
| Container runtime and ECS agent on the host | ApexBank | AWS |
| Database engine patching, backups, Multi-AZ failover | ApexBank | AWS (ApexBank chooses retention and Multi-AZ) |
| Container image contents and base image CVEs | ApexBank | ApexBank (Trivy, Inspector) |
| Application code and dependencies | ApexBank | ApexBank (SonarQube, Dependency-Check) |
| IAM, secrets, KMS key policies | ApexBank | ApexBank |
| Security groups, subnets, endpoints, WAF rules | ApexBank | ApexBank |
| Customer data and its classification | ApexBank | ApexBank |

The point for the report: Fargate and RDS move patching and platform availability to AWS, but data, identity, code and configuration always stay with ApexBank, which is why Phases 2 to 4 exist.

**Exit criteria**

- [ ] From the internet only the ALB answers; the database and task IPs are unreachable
- [ ] Golden path still passes with all AWS calls going through VPC endpoints
- [ ] Customer A's token cannot read customer B's wallet (returns 403)
- [ ] IAM table above matches the policies in Terraform; Access Analyzer findings resolved
- [ ] Security Hub score and AWS Config compliance recorded

**Evidence to capture:** VPC and security-group diagram, endpoint list, WAF rules, IAM policy JSON per role, KMS key list, Security Hub score, Config compliance, 403 test output.

**Rubric criteria advanced:** 3 (IAM, encryption, network and container isolation, Shared Responsibility).

## Phase 5 – Data management, decoupling and resilience

**Goal:** loan disbursement and notifications run through Amazon SNS and SQS with zero message loss, files move between S3 storage classes automatically by age, and every failure scenario has a mechanism with a stated RTO and RPO.

**Build – decoupling with queues (replaces the Phase 1 synchronous call)**

1. SNS topics `loan-events` and `payment-events` fan out to SQS queues: `payment-disbursement` (subscribed to `loan-events`), `notification-loan` and `notification-payment`. Each queue has a dead-letter queue (redrive after 5 failed receives), long polling, and a visibility timeout longer than the worst-case processing time.
2. **Transactional outbox:** when loan-service approves a loan, it writes the loan row and an `outbox` row in the same database transaction. A relay publishes outbox rows to SNS and marks them sent. If the service crashes between commit and publish, the relay resends on restart, so an approved loan is never lost. Keep sent rows for 24 hours so they can be replayed after a regional failover.
3. **Idempotent consumers:** SQS standard queues deliver at least once, so payment-service records each event ID in an `inbox` table inside the disbursement transaction; a redelivered `LoanApproved` never pays twice. Consumers use Spring Cloud AWS `@SqsListener`. (SNS/SQS FIFO with the outbox event ID as the deduplication ID is the option if strict per-wallet ordering is needed.)
4. notification-service scales from 0 tasks on the queue's visible-message count (step scaling on a CloudWatch alarm).
5. Why this matters for the scenario: on salary day, disbursements and notifications queue up and drain at a safe rate instead of exhausting threads and connection pools on the hot path; P2P payments stay synchronous and sub-second because they only touch payment-service and its database.

**Build – storage tiering**

| Data | Store | Tiering / protection |
| --- | --- | --- |
| Wallets, ledger, loans, customers | RDS for PostgreSQL (database per service) | Transactional; automated backups with PITR; Multi-AZ in production profile |
| KYC documents | S3 prefix `kyc/` | Standard 0–30 days, Standard-IA after 30 days, Glacier Flexible Retrieval after 180 days, expired at end of retention period |
| Monthly statements | S3 prefix `statements/` | Standard for the current month, Standard-IA after 30 days, Glacier Instant Retrieval after 365 days (customers can still download old statements instantly) |
| Audit trail | Separate S3 bucket | Object Lock in compliance mode (write once, read many); Glacier Deep Archive after 1 year |
| Logs, traces, metrics | CloudWatch Logs, X-Ray, CloudWatch metrics | Never in the relational database; retention set in Phase 6, long-term export to S3 |

Lifecycle rules live in Terraform; versioning and Block Public Access on every bucket. S3 Intelligent-Tiering is the alternative where access patterns are unpredictable. Confirm the exact legal retention period with ApexBank's record-keeping rules (open question for the report).

**Build – high availability and multi-region DR**

1. RDS: automated backups (point-in-time restore, retention up to 35 days) and cross-region backup replication to ap-southeast-1. The production profile uses Multi-AZ (a synchronous standby in another AZ) plus a cross-region read replica that can be promoted; Aurora PostgreSQL with Aurora Global Database is the stronger alternative.
2. ECS services spread tasks across three AZs; minimum 2 tasks on the payment path.
3. A warm-standby copy of the stack in ap-southeast-1 from the same Terraform at minimum scale; Route 53 failover routing with health checks switches DNS to it.
4. Replicated dependencies: Secrets Manager multi-Region secrets, ECR cross-region replication, S3 Cross-Region Replication for KYC, statements and audit buckets.
5. After a regional failover, the DR relay replays the last 24 hours of outbox events; inbox tables discard the duplicates, so no event is lost and none is applied twice.
6. Add a Terraform variable `profile` (`student` or `production`). Apply `student`; run `terraform plan -var profile=production` and keep the output as evidence that the full design is codified, without spending the credit.

**RTO and RPO per failure scenario**

| Failure | Mechanism | RPO | RTO target |
| --- | --- | --- | --- |
| One task crashes | ECS replaces it; minimum 2 tasks keep serving | 0 | Seconds |
| Bad release | Blue/green rollback or deployment circuit breaker | 0 | Under 5 minutes |
| Availability Zone outage | Tasks in 3 AZs; RDS Multi-AZ synchronous standby ([RPO 0](https://repost.aws/questions/QUaqdVjBiLT2uR_9DeA3btmw/rpo-for-multiple-az-rds); [failover typically 60–120 s, about 35 s for a Multi-AZ DB cluster](https://oneuptime.com/blog/post/2026-02-12-enable-rds-multi-az-high-availability/view)) | 0 | Under 2 minutes |
| Consumer service down | Messages wait in SQS; outbox resends unpublished events | 0 | Drains on recovery |
| Accidental delete or corruption | Point-in-time restore to just before the event; Secrets Manager recovery window | Minutes | Under 1 hour |
| Whole region lost | Route 53 failover, promote cross-region replica, outbox replay | Seconds (replication lag) | Under 1 hour |

**Be explicit about the RPO = 0 trade-off.** Synchronous replication across AZs gives RPO 0 inside a region. Cross-region replication is asynchronous, so a full regional disaster can lose the last few seconds of database writes; making it synchronous would add Mumbai–Singapore round trips to every payment and break the sub-second latency target. Stating this trade-off clearly reads as architectural maturity, not as a gap. For 99.99%, show a composite SLA calculation using the published SLA of each component in the request path (ALB, ECS/Fargate, RDS Multi-AZ, SQS), and show that a second region is what lifts the total.

**Exit criteria**

- [ ] Golden path passes with disbursement and notification now asynchronous
- [ ] Stop payment-service, approve three loans, restart it: all three disbursements appear exactly once
- [ ] Kill loan-service between commit and publish (test hook): the event is still delivered
- [ ] A poison message lands in the dead-letter queue
- [ ] Lifecycle rules visible on the buckets; audit bucket Object Lock active
- [ ] Point-in-time restore of the database to a new instance completed and timed

**Evidence to capture:** event flow diagram, outbox and inbox tables, the stop-and-restart test, DLQ screenshot, lifecycle rule JSON, Object Lock settings, PITR restore timing, RTO/RPO table, `terraform plan` output for the production profile.

**Rubric criteria advanced:** 4 (tiering, queue decoupling, multi-region DR with RTO/RPO), 1 (fault tolerance under load).

## Phase 6 – Observability, autoscaling proof and FinOps

**Goal:** the team can see every request across services down to JVM heap and GC, gets alerted before customers notice, proves the system survives a 3,000% spike with sub-second payments, and can show what it costs per transaction.

**Build – observability**

1. Bake the AWS Distro for OpenTelemetry (ADOT) Java agent into every image (`JAVA_TOOL_OPTIONS=-javaagent:/otel/aws-opentelemetry-agent.jar`) and enable CloudWatch Application Signals with the CloudWatch agent as a sidecar in each task. No code changes: it captures requests, dependencies (JDBC, SQS, SNS, HTTP), errors and distributed traces in X-Ray across the gateway and services, plus [JVM runtime metrics](https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/AppSignals-MetricsCollected.html) (garbage collection, memory pools, threads).
2. Turn on CloudWatch Container Insights for the ECS cluster: CPU, memory and network per service and task.
3. Custom business metrics with Micrometer: loans approved per minute, payment latency, outbox backlog, inbox duplicates rejected.
4. Structured JSON logs to CloudWatch Logs carrying the trace ID and correlation ID, so one Logs Insights query shows a payment's whole journey.
5. A CloudWatch dashboard: golden-path request rate and p95 latency, error rate, running tasks per service, JVM heap and GC, RDS CPU and connections, SQS visible and dead-lettered messages.
6. Application Signals service-level objectives: payment p95 latency under 1 s and availability 99.99%, with error-budget burn shown.
7. A CloudWatch Synthetics canary that runs the golden path every few minutes.

**Alarms (CloudWatch, to an SNS topic emailing the team)**

| Signal | Threshold (starting point) | Why |
| --- | --- | --- |
| Payment API p95 latency | Above 800 ms for 5 min | Early warning before the 1 s target is breached |
| ALB target 5xx rate | Above 1% for 5 min | Failed payments |
| Dead-letter queue messages | Any message | Possible lost disbursement needs a human |
| JVM heap used | Above 85% for 10 min | Memory leak or undersized task |
| Running tasks at max | 10 min at max tasks | Scaling ceiling reached |
| RDS CPU or connections | Above 80% | Database becoming the bottleneck |
| Synthetics canary | 2 failed runs in a row | Outage |
| SLO error budget | Burn rate above agreed level | Reliability target at risk |

Budget alerts come from AWS Budgets (Phase 0) and Cost Anomaly Detection.

**Build – spike test (the scenario's 3,000% surge)**

1. k6 script running the golden path: baseline load for 5 minutes, ramp to 31 times baseline (a 3,000% increase) in 1 minute, hold 10 minutes, ramp down. Scale absolute numbers to what the credit can afford; the ratio is what matters.
2. Thresholds that fail the test: payment p95 below 1 s, error rate below 0.1%, and a post-test ledger check showing debits equal credits with no duplicate transfers.
3. Watch tasks scale out and back in on the dashboard and record the chart. Fargate tasks take time to start, so keep minimum tasks on the hot path and use Spring AOT or class-data sharing to shorten JVM startup.
4. Tune from the results: target-tracking values, cooldowns, min and max tasks, task size, and the connection-pool budget. Rule: max tasks × pool size per task must stay below RDS `max_connections`; if not, lower the pool size (virtual threads make small pools viable) or put RDS Proxy in front of the database in the production profile. This directly explains how the redesign fixes the monolith's connection-pool timeouts.

**Build – FinOps**

1. Pay for use: Fargate tasks sized from measured CPU and memory, scaling in when load drops; notification-service and the dev environment scale to 0 tasks.
2. Graviton: build multi-architecture images and run Fargate on ARM64, which is priced lower than x86.
3. Fargate Spot for notification-service and dev, which tolerate interruption because work waits in SQS.
4. Scheduled scale-down: an EventBridge Scheduler rule sets dev desired counts to 0 at night; stop the RDS instance when not in use.
5. AWS Budgets with actual and forecast alerts, Cost Anomaly Detection, and Cost Explorer grouped by the activated `service` and `env` tags.
6. Network cost: compare a NAT gateway with VPC endpoints in the pricing calculator; in the student profile, place endpoints in two AZs only.
7. Telemetry cost control: CloudWatch Logs retention of 30 days, trace sampling, no high-cardinality custom metric dimensions.
8. Production levers (documented): Compute Savings Plans (cover Fargate), RDS Reserved Instances, Compute Optimizer and Trusted Advisor reviewed monthly.
9. Unit economics: cost per 1,000 transactions, from Cost Explorer spend divided by request counts from Application Signals.
10. Cost estimates for both the student and production profiles built in the AWS Pricing Calculator and attached to the report.

**Exit criteria**

- [ ] End-to-end X-Ray trace of one golden-path run visible across all services
- [ ] JVM heap, GC and thread charts on the dashboard
- [ ] Every alarm in the table fired at least once in a controlled test
- [ ] Spike test passes its thresholds; task scale-out and scale-in recorded
- [ ] Cost per 1,000 transactions calculated; both cost estimates attached

**Evidence to capture:** Application Signals service map, one end-to-end trace, CloudWatch dashboard, fired alarm emails, k6 summary and task-count chart, Cost Explorer by tag, budget configuration, pricing calculator exports.

**Rubric criteria advanced:** 5 (auto-scaling, budget alerts, JVM and application performance monitoring), 1 (proof the architecture holds under scenario load).

## Phase 7 – Validation, DR drill, report and demo

**Goal:** prove every claim with a test, package the evidence against the rubric, and deliver a demo that shows the system working, failing safely and recovering.

**Build – final validation (a scripted checklist the whole team runs)**

1. Fresh deploy into an empty region using only the pipeline and Terraform; time it.
2. Golden path green on the deployed system.
3. Security replay: the three failing pull requests from Phase 2 still fail; the 403 ownership test; database and task IPs unreachable from the internet; Security Hub score recorded.
4. Resilience drill: stop tasks under load; roll back a bad release through blue/green; stop payment-service with loans in flight and show exactly-once disbursement after restart; run a point-in-time restore; if the production profile is deployed even briefly, force an RDS Multi-AZ failover with a reboot and time it. Record measured RTO and RPO next to the targets from Phase 5.
5. Re-run the spike test on the final build.

**Report structure (mirrors the deliverables, then the rubric)**

1. Introduction, scenario problems (thread exhaustion, pool timeouts, payment failures), and the cloud choice with the Azure-to-AWS mapping table.
2. Deliverable 1 – Microservice and hosting architecture: decomposition, diagram, ECS Fargate vs ECS Express Mode vs EC2 comparison, scaling parameters and spike-test results.
3. Deliverable 2 – DevSecOps pipeline: diagram, each stage and its gate, proof of the failing pull requests, OIDC deployment.
4. Deliverable 3 – Security and secrets: Secrets Manager retrieval flow, IAM task roles, KMS, IAM policy table, network isolation, Shared Responsibility table.
5. Data management and resilience: S3 storage classes, outbox and SNS/SQS, RTO/RPO table with measured values, RPO = 0 trade-off.
6. FinOps and observability: dashboards, alarms, SLOs, cost per transaction, both cost estimates.
7. Limitations and future work (production profile items not deployed, Aurora Global Database, KMS-based JWT signing if not built).
8. Appendix: ADRs, repository link, rubric traceability matrix (below).

**Demo script (about 12 minutes)**

1. Architecture slide (1 min).
2. Open a pull request with a vulnerable dependency, show the pipeline blocking it (2 min, pre-recorded run is fine).
3. Merge a clean change, show the blue/green deployment and traffic shift (2 min).
4. Golden path live through the ALB (2 min).
5. Spike test replay with tasks scaling on the dashboard (2 min).
6. Stop payment-service, approve loans, restart, show exactly-once disbursement (2 min).
7. Secrets Manager: show that properties contain no credentials, then remove the task role's permission to prove where secrets come from (1 min).

**Exit criteria**

- [ ] Every row of the traceability matrix has evidence attached
- [ ] Demo rehearsed twice end to end, with recorded fallback videos for live steps
- [ ] Report reviewed by a teammate who did not write that section
- [ ] Resources destroyed with `terraform destroy` or scaled to zero after marking

**Rubric criteria advanced:** all five, through measured evidence.

## Rubric traceability matrix

Every phrase in each "Excellent" descriptor maps to something built and something shown; where the rubric names an Azure service, the AWS equivalent is given. Also note what keeps you out of the "Good" band, because that is what markers look for first.

| Criterion (weight) | "Excellent" requirement | AWS implementation | Built in | Evidence | Avoids the "Good" gap of… |
| --- | --- | --- | --- | --- | --- |
| 1. Architecture (25%) | Comprehensive decomposition into Spring Boot REST APIs | Six Spring Boot services | Phase 1 | Service table, OpenAPI pages, decomposition diagram | – |
|  | PaaS / container services | ECS on Fargate | Phase 3 | ECS console, Terraform | – |
|  | Clear rationale | ADRs, Fargate vs ECS Express Mode vs EC2 | Phase 0 | ADRs, comparison table | – |
|  | Holds under scenario load | Service Auto Scaling, multi-AZ tasks | Phases 3, 6 | Scaling parameter table, spike test results, task-count chart | Minor gaps in scaling parameters |
| 2. DevSecOps (25%) | Maven build | GitHub Actions + Maven | Phase 2 | Workflow run | – |
|  | SonarQube code scanning | SonarQube quality gate | Phase 2 | Quality gate, failed PR | Only basic security scanning |
|  | Trivy / OWASP container checks | Trivy, Dependency-Check, Inspector | Phases 2, 4 | Trivy SARIF, Dependency-Check report, failed PR | Only basic security scanning |
|  | Automated cloud deployment | OIDC role, ECS blue/green, approval gate | Phase 3 | CD run, deployment history, rollback | – |
| 3. Security (20%) | Secure secrets retrieval (Key Vault) | Secrets Manager + KMS + task roles | Phase 3 | No credentials in properties; permission-removal test | – |
|  | Encryption | KMS at rest, TLS in transit | Phase 4 | Key list, TLS policy, `rds.force_ssl` | – |
|  | RBAC | IAM least-privilege roles, Identity Center | Phases 3, 4 | IAM table vs policy JSON, Access Analyzer | – |
|  | Network / container isolation | Private subnets, security groups, VPC endpoints, WAF, non-root images | Phase 4 | VPC diagram, endpoint list, WAF rules | Omissions in network or container isolation |
|  | Shared Responsibility placement | EC2 vs Fargate table | Phase 4 | Responsibility table | – |
| 4. Data and resilience (15%) | Storage tiering Hot / Cool / Archive | S3 Standard / Standard-IA / Glacier | Phase 5 | Lifecycle rules, storage table | – |
|  | Decoupling via queues | SNS + SQS, outbox, inbox | Phase 5 | Stop-restart test, DLQ | Queue integration lacks detail |
|  | Multi-region DR with RTO / RPO | Multi-AZ RDS, cross-region replica, Route 53 failover | Phases 5, 7 | RTO/RPO table with measured values, production plan output | DR mechanisms lack detail |
| 5. FinOps and observability (15%) | Cost optimisation: auto-scaling | Target tracking, scale to zero, Graviton, Fargate Spot | Phases 3, 6 | Scaling policies, right-sizing before/after | – |
|  | Budget alerts | AWS Budgets, Cost Anomaly Detection | Phases 0, 6 | Budget config, alert email | – |
|  | Deep JVM and APM monitoring (Application Insights) | ADOT agent, Application Signals, X-Ray, Container Insights | Phase 6 | JVM charts, service map, end-to-end trace, alarms, SLOs | Basic monitoring using logs only |

## Student budget vs production profile, risks and tips

Deploy the student profile and codify the production profile: one Terraform codebase, one `profile` variable. Markers reward a design that is production-grade on paper and proven at small scale.

| Component | Student profile (deployed) | Production profile (in Terraform, shown via plan) |
| --- | --- | --- |
| ECS on Fargate | Single region, low minimums, Graviton, Fargate Spot for async work | Three AZs in two regions, min 2 on hot path, Savings Plans |
| Database | RDS PostgreSQL Single-AZ, small Graviton instance, PITR, cross-region backup copy | RDS Multi-AZ DB cluster or Aurora Global Database, RDS Proxy, cross-region replica |
| Messaging | SNS + SQS standard with DLQs | Same, plus FIFO where strict ordering is required |
| Registry | ECR with scan on push | ECR with cross-region replication and Inspector enhanced scanning |
| Edge | ALB with WAF (or CloudFront in front) | CloudFront + WAF + Shield Advanced, Route 53 failover |
| Network | VPC endpoints in two AZs | VPC endpoints in all AZs, TLS between services via Private CA |

**Risks and how to avoid them**

| Risk | Mitigation |
| --- | --- |
| Credit runs out before marking | Budget and anomaly alerts from Phase 0; scale to 0 at night; stop RDS when idle; build the production profile only as a plan |
| Free plan or Learner Lab blocks a service or IAM role creation | Check in Phase 0; use the Paid plan with credits and budgets if needed |
| HTTPS needs a certificate, and ACM needs a domain name | Register a cheap domain in Route 53, or put CloudFront in front of the ALB (its default domain serves HTTPS) and allow only CloudFront to reach the ALB |
| Settings that are hard to change later (VPC and subnet layout, RDS encryption) | Include them in the first Terraform apply in Phase 3 |
| Deleted secrets keep their name during the recovery window | Use unique secret names per environment; never rely on recreating the same name at once |
| Dependency-Check is slow or rate-limited without an NVD API key | Request a free key early and cache the vulnerability database between runs |
| Services built in isolation do not fit together | OpenAPI contracts first (Phase 0) and the golden path in CI from Phase 2 |
| Evidence rebuilt at the last minute | Capture screenshots at each phase exit into `docs/evidence/phase-N/` |

**Tips that move a report from Good to Excellent**

- Quantify everything: scaling thresholds, measured p95 latency, measured RTO and RPO, cost per 1,000 transactions.
- Show negative tests (blocked pull requests, 403s, permission removal); they prove controls work.
- State trade-offs openly, especially cross-region RPO and student versus production profile.
- Tie each design choice back to a scenario symptom: virtual threads and pool budgeting fix thread and pool exhaustion; queues absorb salary-day spikes; idempotency and outbox prevent payment failures and duplicates.
- Always pair an Azure term from the rubric with its AWS equivalent so the marker can tick the box.

## Sources

- [AWS Free Tier – $100 credit at sign-up, up to $200, Free plan up to 6 months](https://aws.amazon.com/free)
- [Amazon ECS built-in blue/green deployments (July 2025)](https://aws.amazon.com/about-aws/whats-new/2025/07/amazon-ecs-built-in-blue-green-deployments/?nc1=h_ls)
- [RDS Multi-AZ RPO discussion on AWS re:Post](https://repost.aws/questions/QUaqdVjBiLT2uR_9DeA3btmw/rpo-for-multiple-az-rds)
- [RDS Multi-AZ instance vs DB cluster failover times](https://oneuptime.com/blog/post/2026-02-12-enable-rds-multi-az-high-availability/view)
- [CloudWatch Application Signals – JVM runtime metrics](https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/AppSignals-MetricsCollected.html)
- [Spring Cloud AWS Secrets Manager with `spring.config.import`](https://www.bacancytechnology.com/qanda/cloud/use-spring-cloud-starter-aws-secrets-manager-config)

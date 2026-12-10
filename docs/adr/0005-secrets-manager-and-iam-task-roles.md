# ADR-0005: Keep secrets in AWS Secrets Manager and grant access with IAM task roles

- **Status:** Proposed
- **Date:** 2026-12-10

## Context

Regulation requires encrypted secret management with no secrets in code, properties files, images or pipelines. The services need database credentials, and identity-service needs the JWT private key.

## Decision Drivers

- No long-lived AWS keys and no secrets at rest in the repository or images
- Each service can read only its own secrets
- Rotation without rebuilding images
- Auditable access

## Considered Options

1. **AWS Secrets Manager + KMS + IAM task roles**, fetched by the application
2. **Plain environment variables** set at deployment
3. **SSM Parameter Store** (SecureString) + KMS + IAM task roles

| | Secrets Manager | Environment variables | Parameter Store |
|---|---|---|---|
| Encrypted at rest | Yes, KMS | Not in the task definition | Yes, KMS |
| Access control and audit | IAM per secret, CloudTrail | Anyone who can read the task definition sees them | IAM per parameter, CloudTrail |
| Rotation | Built in | Manual redeploy | Must be built |
| Cost | Per secret and per API call | None | Standard parameters free |

## Decision Outcome

Chosen: **option 1**. Each service has its own task role allowed to read only its own secret and use its key. The SDK obtains temporary credentials from the task role, so there are no access keys. Locally, values come from a git-ignored `.env` file and mounted PEM files.

**Why the Java application fetches at runtime** (`spring.config.import`) rather than ECS injecting environment variables: values do not appear in the container environment, the same code works locally, and the application can be extended to pick up rotated values. ECS `secrets` injection is the simpler alternative.

**Rotation:** Secrets Manager rotates database credentials. A startup import reads a secret **once**, so services also need a refresh on authentication failure, a credential-aware JDBC library (a new dependency needing approval) or a rolling redeploy. JWT keys rotate by publishing the new `kid` in JWKS before signing with it, and keeping the old public key until its tokens expire.

## Shared Responsibility Model

| Duty | AWS | ApexBank |
|---|---|---|
| Physical security, hosts, Fargate runtime patching | Yes | |
| Availability and security of the Secrets Manager and KMS services, key hardware | Yes | |
| Encryption capability | Provides it | Enables it, chooses keys, writes key policies |
| IAM task roles and least privilege | | Yes |
| Which values are secrets, what is stored, rotation setup | | Yes |
| Application never logging or exposing secrets | | Yes |
| Container image contents, dependencies, developer machines and `.env` | | Yes |

## Consequences

- A service cannot start if Secrets Manager is unreachable or its permission is missing. This is intentional fail-fast.
- Secrets exist in application memory, so a compromised service exposes its own secrets, though not other services'.
- Spring Cloud AWS is added only in Phase 3.

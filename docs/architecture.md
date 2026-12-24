# Architecture overview

ApexBank's micro-lending and P2P payment monolith, split into six Spring Boot services. Decisions are recorded in [`adr/`](adr/README.md) (all currently Proposed); the API contracts are in [`../contracts/openapi/`](../contracts/openapi/).

## 1. Service catalog

| Service | Port | Database | Owns | Called by |
|---|---|---|---|---|
| api-gateway | 8080 | — | Routing, JWT check, rate limits, correlation IDs | Clients |
| identity-service | 8081 | `identity_db` | Users, credentials, roles, JWT issuing, JWKS, service tokens | Gateway, loan-service, payment-service |
| customer-service | 8082 | `customer_db` | Customer profile, KYC status | Gateway, loan-service |
| loan-service | 8083 | `loan_db` | Loan applications, scoring, decisions | Gateway |
| payment-service | 8084 | `payment_db` | Wallets, double-entry ledger, transfers, disbursements, idempotency | Gateway, loan-service |
| notification-service | 8085 | `notification_db` | Notifications, append-only audit trail | Gateway, loan-service, payment-service |

**Data ownership rule:** a service reads and writes only its own database. Data from another service is obtained only through that service's API (later: events). No shared tables, no cross-database queries. See [ADR-0002](adr/0002-database-per-service.md).

**Identity rule:** `customerId` == `userId` == JWT `sub`. One user is one customer.

## 2. Phase 1: local architecture

Docker Compose on one machine. Only the gateway port is published (PostgreSQL is also bound to `127.0.0.1` for debugging). Related: [ADR-0002](adr/0002-database-per-service.md), [ADR-0003](adr/0003-communication-sync-then-async.md), [ADR-0006](adr/0006-jwt-rs256-with-jwks.md), [ADR-0007](adr/0007-service-to-service-authentication.md).

```mermaid
flowchart TB
    client([Client / Newman])
    subgraph compose["Docker Compose network"]
        gw["api-gateway :8080"]
        id["identity-service :8081"]
        cu["customer-service :8082"]
        lo["loan-service :8083"]
        pa["payment-service :8084"]
        no["notification-service :8085"]
        subgraph pg["PostgreSQL 16 (one container, five databases)"]
            idb[("identity_db")]
            cdb[("customer_db")]
            ldb[("loan_db")]
            pdb[("payment_db")]
            ndb[("notification_db")]
        end
    end

    client --> gw
    gw --> id & cu & lo & pa & no
    lo -->|"KYC status"| cu
    lo -->|"disbursement"| pa
    lo -->|"loan decision"| no
    pa -->|"payment events"| no
    lo -.->|"service token"| id
    pa -.->|"service token"| id
    id --> idb
    cu --> cdb
    lo --> ldb
    pa --> pdb
    no --> ndb
```

The gateway and every resource server also fetch the public keys from identity-service (`/.well-known/jwks.json`). `/internal/**` always returns `404` at the gateway.

### Tokens

| Token | `sub` | Used for |
|---|---|---|
| User token (15 min) | Customer UUID | All `/api/v1` calls; forwarded only on the inline customer lookup |
| Service token (5 min) | `svc:<clientId>` | Every disbursement (inline and retry), all notifications (loan-service and payment-service) |

Public `/api/v1` endpoints reject service tokens, and `POST /internal/v1/disbursements` and `POST /internal/v1/notifications` reject user tokens (`403`). See [ADR-0006](adr/0006-jwt-rs256-with-jwks.md) and [ADR-0007](adr/0007-service-to-service-authentication.md).

## 3. Golden path: loan application to notification

Related: [ADR-0003](adr/0003-communication-sync-then-async.md), [ADR-0007](adr/0007-service-to-service-authentication.md). Service tokens are cached; the request to identity-service happens only when the cached one is missing or near expiry.

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant G as api-gateway
    participant L as loan-service
    participant K as customer-service
    participant P as payment-service
    participant I as identity-service
    participant N as notification-service

    C->>G: POST /api/v1/loans [user token, Idempotency-Key]
    G->>L: forward [user token]
    L->>K: GET /internal/v1/customers/{id} [forwarded user token]
    K-->>L: kycStatus VERIFIED
    L->>L: score and commit APPROVED
    opt loan-service has no valid cached service token
        L->>I: POST /internal/v1/service-tokens [HTTP Basic]
        I-->>L: service token
    end
    L->>P: POST /internal/v1/disbursements [service token, key loan-#lt;loanId#gt;]
    P->>P: debit LOAN_POOL, credit wallet, store idempotency record (one transaction)
    P-->>L: 201 disbursement COMPLETED
    L->>L: commit DISBURSED
    L-->>G: 201 loan
    G-->>C: 201 APPROVED, DISBURSED
    Note over L,N: Notifications run after commit on separate threads. The responses do not wait.
    L--)N: async: POST /internal/v1/notifications LOAN_APPROVED [service token]
    opt payment-service has no valid cached service token
        P->>I: POST /internal/v1/service-tokens [HTTP Basic]
        I-->>P: service token
    end
    P--)N: async: POST /internal/v1/notifications LOAN_DISBURSED [service token]
```

Notifications are asynchronous (bounded executor, 2 s timeout). A failure is logged and never delays or fails the loan or the payment.

## 4. Disbursement retry

If the inline call fails, or loan-service stops before recording the result, a job finishes the work. It has no customer request, so it uses a service token. Related: [ADR-0003](adr/0003-communication-sync-then-async.md), [ADR-0007](adr/0007-service-to-service-authentication.md).

```mermaid
flowchart TD
    job["loan-service retry job (every 30 s)"] --> pick["Select loans in DISBURSEMENT_PENDING,<br/>or APPROVED with updated_at older than 60 s"]
    pick --> cached{"Valid cached<br/>service token?"}
    cached -->|no| ident["identity-service<br/>POST /internal/v1/service-tokens<br/>(HTTP Basic)"]
    cached -->|yes| pay
    ident -->|"scope payments:disburse"| pay["POST payment-service /internal/v1/disbursements<br/>service token<br/>Idempotency-Key: loan-#lt;loanId#gt;"]
    pay --> seen{"Disbursement already exists<br/>for this loanId?"}
    seen -->|"yes: already paid"| replay["Return the original result<br/>no second debit"]
    seen -->|no| post["One transaction: debit pool, credit wallet,<br/>save idempotency record"]
    replay --> done["loan-service marks the loan DISBURSED"]
    post --> done
    pay -.->|"unreachable or error"| later["Loan stays as it is,<br/>retried on the next run"]
```

### Why this cannot pay twice

1. Every attempt for a loan, inline or retried, uses the same key `loan-<loanId>`.
2. The idempotency record is written in the **same transaction** as the ledger entries, so money cannot move without the record.
3. For disbursements the record is scoped to the body's `customerId`, not the caller, so it does not depend on which token made the attempt.
4. If two attempts run at once, the unique constraint lets only one commit.
5. Records may be purged after 24 hours. payment-service looks up the disbursement by `loanId` before posting and returns the original result (only if customer, amount and currency match). A unique index on `ledger_transaction(reference_id)` for disbursements is the backstop.

## 5. Target AWS architecture (target, built in Phases 3–6)

Region ap-southeast-2 (AWS-assigned for our account type); second-region DR is design only (not drawn). Related: [ADR-0001](adr/0001-hosting-ecs-fargate.md), [ADR-0002](adr/0002-database-per-service.md), [ADR-0003](adr/0003-communication-sync-then-async.md), [ADR-0004](adr/0004-infrastructure-as-code-terraform.md), [ADR-0005](adr/0005-secrets-manager-and-iam-task-roles.md).

```mermaid
flowchart TB
    client([Customer])
    r53["Route 53"]
    gha["GitHub Actions (OIDC)"]

    subgraph vpc["VPC across 3 Availability Zones — TARGET, built in Phases 3–6"]
        subgraph public["Public subnets"]
            alb["Application Load Balancer + AWS WAF"]
        end
        subgraph private["Private subnets (AZ a, b, c): ECS services on Fargate"]
            gw["api-gateway"]
            id["identity-service"]
            cu["customer-service"]
            lo["loan-service"]
            pa["payment-service"]
            no["notification-service"]
        end
        subgraph isolated["Isolated subnets"]
            rds[("RDS for PostgreSQL<br/>one database per service")]
        end
        vpce["VPC endpoints"]
    end

    subgraph aws["AWS regional services"]
        sns["SNS topics"]
        sqs["SQS queues + dead-letter queues"]
        s3[("S3")]
        sm["Secrets Manager + KMS"]
        ecr["ECR"]
        cw["CloudWatch + X-Ray"]
    end

    client --> r53 --> alb --> gw
    gw --> id & cu & lo & pa & no
    lo -->|"KYC (Service Connect)"| cu
    private --> rds
    private --> vpce
    vpce --> sns & sqs & s3 & sm & ecr & cw
    lo -.->|"loan events"| sns
    pa -.->|"payment events"| sns
    sns --> sqs
    sqs -.->|"consume"| pa
    sqs -.->|"consume"| no
    cu -.->|"KYC documents"| s3
    no -.->|"audit and statements"| s3
    gha -->|"push images"| ecr
```

- Only the load balancer accepts internet traffic. Tasks have no public IP.
- Each service has its own IAM task role and reads only its own secrets.
- From Phase 5, disbursement and notifications go through a transactional outbox, SNS and SQS instead of direct calls. P2P payments stay synchronous.
- Dotted lines show logical flows; the network path to AWS services is through the VPC endpoints.
- Only the production profile (Multi-AZ) meets RPO 0.

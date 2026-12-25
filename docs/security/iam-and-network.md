# IAM and network

`infra/main` is currently destroyed. This page describes what the code creates.

## IAM roles

| Role | May do | Proof |
|---|---|---|
| `apexbank-task-execution` | Write logs to `/ecs/apexbank`. Read the 6 secrets that db-init injects: the RDS master secret and the 5 database secrets. | [iam.tf](../../infra/main/iam.tf) `task_execution`, [ecs.tf](../../infra/main/ecs.tf) `db_init` |
| `apexbank-task-<service>` (five services) | Read only the secrets that service needs. | [iam.tf](../../infra/main/iam.tf) `task_role_secrets` |
| `apexbank-task-api-gateway` | Nothing: the role has no policy. | [iam.tf](../../infra/main/iam.tf) `api-gateway = []` |
| `apexbank-github-deploy` | Deploy the services. Only a job in the `prod` environment of this repository can assume it, through OIDC. | Trust: [bootstrap/main.tf](../../infra/bootstrap/main.tf). Permissions: [iam.tf](../../infra/main/iam.tf) `github_deploy` |
| `apexbank-nat` | Attach and modify network interfaces tagged `Name=apexbank-nat`. | [network.tf](../../infra/main/network.tf) `fck_nat` (module 1.6.1) |

- identity-service also reads both client secrets. This is needed: it checks the loan and payment service clients.
- `apexbank-github-deploy` uses `"*"` only for `ecs:RegisterTaskDefinition` and `ecs:DescribeTaskDefinition`, because
  the API does not support anything narrower. Updating services and passing roles are limited to named resources.
- The NAT role's Session Manager (SSM) permission was first removed by hand in the console. The code now matches:
  `attach_ssm_policy = false`.
- The ECS roles can be assumed only for this account (`aws:SourceAccount` in `ecs_tasks_trust`).

## Security groups

| Group | Inbound | Outbound |
|---|---|---|
| `apexbank-sg-alb` | 80, only from the CloudFront origin-facing prefix list | 8080 to `sg-tasks` |
| `apexbank-sg-tasks` | 8080 from `sg-alb`; 8080-8085 from itself | 443 anywhere; 5432 to `sg-db`; 8080-8085 to itself |
| `apexbank-sg-db` | 5432, only from `sg-tasks` | none |
| `apexbank-nat` | everything from the VPC | everything |

Proof: [security_groups.tf](../../infra/main/security_groups.tf); ports in
[services.tf](../../infra/main/services.tf) `service_ports`. The `apexbank-nat` group is the fck-nat module's default
([network.tf](../../infra/main/network.tf)).

Minor finding: only the private subnets need to reach the NAT instance, not the whole VPC. It is the module default
and is left as it is.

## The load balancer cannot be reached directly

```bash
curl --max-time 10 "http://$(terraform -chdir=infra/main output -raw alb_dns_name)/actuator/health"  # times out
curl --max-time 10 "$(terraform -chdir=infra/main output -raw app_url)/actuator/health"              # answers
```

The first times out because `sg-alb` admits only CloudFront
([security_groups.tf](../../infra/main/security_groups.tf) `alb_from_cloudfront`).

## Containers

- They run as a non-root user (`USER app`, UID 10001), for example in the
  [customer-service Dockerfile](../../services/customer-service/Dockerfile).
- They are not privileged: no task definition sets `privileged` ([services.tf](../../infra/main/services.tf)).
- **Read-only root filesystem: deferred.** It was tested on customer-service and failed with
  `Unable to create tempDir ... AccessDeniedException /tmp`: Fargate ephemeral volumes are owned by root and the
  application runs as non-root. The ECS circuit breaker rolled the deployment back
  ([services.tf](../../infra/main/services.tf) `deployment_circuit_breaker`).
- The planned fix is an init container that runs `chmod 1777` on the volume. A `tmpfs` mount at `/tmp` may also work:
  [AWS added `tmpfs` on Fargate in January 2026](https://aws.amazon.com/about-aws/whats-new/2026/01/amazon-ecs-tmpfs-mounts-aws-fargate-managed-instances).
  We have not tried it.

# infra/main

The whole environment: network, database, secrets, ECS, load balancer and CloudFront (Tasks 3.2 to 3.5,
[phase-3.md](../../docs/agent-prompts/phase-3.md)). So far: network, security groups and database (Task 3.2), secrets,
IAM roles, the ECS cluster and the database setup task (Task 3.3), the six services, the load balancer and CloudFront
(Task 3.4). Rules:
[AGENTS.md Section 15](../../AGENTS.md).

State is kept in the S3 bucket made by [`../bootstrap`](../bootstrap/README.md). Put its name into `backend.tf` before
the first `terraform init`.

## Secrets

Terraform creates the secrets empty; [`put-secrets.sh`](../../scripts/aws/put-secrets.sh) fills them. Each value is a
JSON object. The keys are the Spring property names (or the placeholder name) that the service already reads, for
Spring Cloud AWS to import in Task 3.4.

| Secret | Keys inside it | Read by |
|---|---|---|
| `apexbank/identity/db` | `spring.datasource.url`, `spring.datasource.username`, `spring.datasource.password` | identity-service, db-init (password) |
| `apexbank/customer/db` | same three | customer-service, db-init (password) |
| `apexbank/loan/db` | same three | loan-service, db-init (password) |
| `apexbank/payment/db` | same three | payment-service, db-init (password) |
| `apexbank/notification/db` | same three | notification-service, db-init (password) |
| `apexbank/identity/jwt` | `apexbank.jwt.private-key`, `apexbank.jwt.public-key` | identity-service |
| `apexbank/loan/client` | `LOAN_SERVICE_CLIENT_SECRET` | loan-service, identity-service |
| `apexbank/payment/client` | `PAYMENT_SERVICE_CLIENT_SECRET` | payment-service, identity-service |

- identity-service reads both client secrets because it registers the two clients at startup.
- The public key is not secret; it is stored with the private key because the two must match.
- `JWT_KEY_ID` is not secret and will be a plain environment variable.
- api-gateway reads no secrets.
- The RDS master password is in a ninth secret that RDS creates and rotates. Only db-init gets it.

### How a service reads them

In the `aws` profile (`SPRING_PROFILES_ACTIVE=aws`), each service imports its secrets at startup through Spring Cloud
AWS; the names are in its `application-aws.yml` and must match the task roles in `iam.tf`. A secret that cannot be read
stops the service. The task also needs `AWS_REGION` and, for identity-service, `JWT_KEY_ID`. In every other profile
Secrets Manager is off.

## Queues

`queues.tf` makes `apexbank-notifications` and its dead-letter queue `apexbank-notifications-dlq` (both Standard,
SSE-SQS). In the `aws` profile payment-service and loan-service send notifications to the queue and
notification-service reads it; a message that fails 3 times moves to the dead-letter queue.

Both queues were first made by hand in the console (Phase 5) and are not imported. **Delete the console copies
before the next `apply` of a rebuild**, then wait at least 60 seconds: SQS does not allow a deleted name to be used
again sooner.

On a running environment, apply before the new images are deployed: they need the permissions and the queue. As
Terraform ignores changes of a service's task definition, deploy the new revisions of the three services as described
under Services.

## Monitoring

`observability.tf` makes two alarms, the dashboard `apexbank-overview` and three saved log searches
([observability](../../docs/observability/README.md)). The alarms send to the SNS topic `apexbank-alerts`, which
[`../bootstrap`](../bootstrap/README.md) manages: apply that folder first.

## Steps (run by a human)

From the repository root, signed in (`aws login`):

```bash
export AWS_PROFILE=<your profile>
export AWS_REGION=ap-southeast-2
```

1. Get the image digests, then create the infrastructure. The script writes `images.auto.tfvars.json` (not committed)
   with the newest image of each service published from `main`; Terraform needs it for `plan`, `apply` and `destroy`.

   ```bash
   git fetch origin main
   ./scripts/aws/image-digests.sh
   terraform -chdir=infra/main init
   terraform -chdir=infra/main apply
   ```

2. Fill the secrets:

   ```bash
   ./scripts/aws/put-secrets.sh
   ```

3. Create the databases and their users:

   ```bash
   tf() { terraform -chdir=infra/main output "$@"; }
   cluster=$(tf -raw ecs_cluster_name)
   subnets=$(tf -json private_subnet_ids | tr -d '[]" \n')
   group=$(tf -raw tasks_security_group_id)

   task=$(aws ecs run-task --cluster "$cluster" --task-definition "$(tf -raw db_init_task_family)" \
     --launch-type FARGATE \
     --network-configuration "awsvpcConfiguration={subnets=[$subnets],securityGroups=[$group],assignPublicIp=DISABLED}" \
     --query 'tasks[0].taskArn' --output text)
   echo "$task"
   aws ecs wait tasks-stopped --cluster "$cluster" --tasks "$task"
   aws ecs describe-tasks --cluster "$cluster" --tasks "$task" \
     --query 'tasks[0].{exitCode: containers[0].exitCode, reason: stoppedReason}'
   ```

4. Read its log. Success is exit code `0` and five `ready: <name>_db` lines.

   ```bash
   aws logs get-log-events --log-group-name "$(tf -raw log_group_name)" \
     --log-stream-name "db-init/db-init/${task##*/}" --start-from-head \
     --query 'events[].message' --output text
   ```

   If there is no log stream, the task did not start: see `reason` from step 3.

5. Redeploy the services, the ones that are called first. The first tasks started before the secrets and databases
   existed, and a Service Connect client only finds the services that were there when it was deployed.

   ```bash
   for service in identity-service notification-service customer-service payment-service loan-service api-gateway; do
     aws ecs update-service --cluster "$cluster" --service "$service" --force-new-deployment \
       --query 'service.serviceName' --output text
     aws ecs wait services-stable --cluster "$cluster" --services "$service"
   done
   ```

6. Run the golden path against the public URL. CloudFront takes some minutes to deploy after the first apply. The
   ledger check is skipped: the database is private.

   ```bash
   BASE_URL="$(tf -raw app_url)" ./scripts/golden-path.sh
   ```

Running step 3 again is safe. After `put-secrets.sh --rotate`, run it again to give the database the new passwords.

`terraform destroy` removes the secrets at once, with their values. After the next `apply`, repeat steps 2 and 3.

## Services

- Fargate Spot, 0.25 vCPU and 1 GB, one task each (api-gateway and identity-service scale from 1 to 3 on CPU,
  `autoscaling.tf`). If the Free plan refuses Spot: `terraform apply -var use_spot=false`
  (keep passing it, or put `use_spot = false` in a `terraform.tfvars`).
- Terraform ignores changes of a service's task definition after it is created. A new image or environment variable
  registers a new revision; deploy it with `aws ecs update-service --task-definition apexbank-<service>`.
- Clients use HTTPS to CloudFront; CloudFront calls the load balancer over plain HTTP (ADR-0008). The load balancer
  accepts CloudFront's addresses only, which includes other people's distributions.
- The gateway believes `X-Forwarded-For` only from the VPC (`GATEWAY_TRUSTED_PROXIES`), and the load balancer passes
  the header on unchanged, so rate limits apply per client address.

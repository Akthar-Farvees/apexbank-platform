# Shared responsibility

AWS secures the cloud; ApexBank secures what it puts in it.

| Layer | Who | Evidence |
|---|---|---|
| Data centres, hardware, physical network | AWS | [AWS shared responsibility model](https://aws.amazon.com/compliance/shared-responsibility-model/) |
| Fargate host, operating system and container runtime | AWS | [services.tf](../../infra/main/services.tf) `FARGATE`: we manage no servers |
| RDS operating system and engine patching | AWS | [database.tf](../../infra/main/database.tf) `aws_db_instance`, `engine_version = "16"` |
| Image contents | ApexBank | [Dockerfiles](../../services/customer-service/Dockerfile) (OS patching, non-root), [.trivyignore](../../.trivyignore) |
| Application code | ApexBank | [services/](../../services), CI in [.github/workflows](../../.github/workflows) |
| IAM | ApexBank | [iam.tf](../../infra/main/iam.tf), [bootstrap/main.tf](../../infra/bootstrap/main.tf) |
| Secrets | ApexBank (AWS runs Secrets Manager) | [secrets.tf](../../infra/main/secrets.tf), [put-secrets.sh](../../scripts/aws/put-secrets.sh) |
| Network configuration | ApexBank | [network.tf](../../infra/main/network.tf), [security_groups.tf](../../infra/main/security_groups.tf) |
| Encryption choices | ApexBank | [encryption.md](encryption.md) |
| Backups | ApexBank chooses, RDS takes them: 1 day on the Free plan | [database.tf](../../infra/main/database.tf) `backup_retention_period = 1` |

One exception: the NAT instance is an EC2 machine ([network.tf](../../infra/main/network.tf) `fck_nat`), so its
operating system is ApexBank's to patch.

## Why Fargate and RDS

On EC2 we would have to patch the operating system, keep the container runtime current, size and replace servers, and
install, patch and back up PostgreSQL ourselves. With Fargate and RDS, AWS does the host, runtime and database engine
work, so a small team has fewer layers that it can get wrong. We remain responsible for what runs in the containers,
who may access what, and how the data is protected.

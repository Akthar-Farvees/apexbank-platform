# Encryption

| Data | Protection | Proof |
|---|---|---|
| RDS storage | Encrypted at rest, AWS-managed key `aws/rds` | [database.tf](../../infra/main/database.tf) `storage_encrypted = true`, no `kms_key_id` |
| RDS connections | TLS required by the server and requested by every client | [database.tf](../../infra/main/database.tf) `rds.force_ssl`; [put-secrets.sh](../../scripts/aws/put-secrets.sh) `sslmode=require`; [ecs.tf](../../infra/main/ecs.tf) `PGSSLMODE` |
| Secrets Manager | Encrypted with `aws/secretsmanager` | [secrets.tf](../../infra/main/secrets.tf), no `kms_key_id` |
| Terraform state bucket | SSE-S3, versioning, public access blocked | [bootstrap/main.tf](../../infra/bootstrap/main.tf) |
| CloudWatch Logs | Encrypted with an AWS-owned key (the default) | [ecs.tf](../../infra/main/ecs.tf) log group, no `kms_key_id` |
| Users to CloudFront | HTTPS; HTTP is redirected | [cloudfront.tf](../../infra/main/cloudfront.tf) `redirect-to-https` |
| CloudFront to ALB | **Plain HTTP: known gap** | [cloudfront.tf](../../infra/main/cloudfront.tf) `http-only` |

- The gap means passwords and tokens are not encrypted on that hop. Fixing it needs a custom domain and a certificate
  on the load balancer.
- `sslmode=require` encrypts the database connection but does not verify the server's certificate.
- Calls between services (Service Connect) are also plain HTTP inside the VPC: no TLS is configured in
  [services.tf](../../infra/main/services.tf).

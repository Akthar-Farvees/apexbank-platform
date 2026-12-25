# Security

- [IAM and network](iam-and-network.md)
- [Encryption](encryption.md)
- [Shared responsibility](shared-responsibility.md)

## Known risks and future improvements

- **No AWS WAF** on CloudFront (monthly cost). The gateway's rate limits are the only request throttle.
- **No custom domain**, so no end-to-end TLS: CloudFront calls the load balancer over HTTP.
- **AWS-managed keys only.** A customer-managed KMS key would give control over key policy and rotation.
- **Public load balancer.** CloudFront VPC origins would allow a private ALB.
- **Writable root filesystem** in the containers. Planned fix: an init container
  ([details](iam-and-network.md#containers)).
- **NAT security group** admits the whole VPC; it could be narrowed to the private subnets.
- **Password in the RDS log:** if `ALTER ROLE` failed in db-init, the server could log the statement with the password.
  `VERBOSITY=terse` only keeps it out of the task's own output ([ecs.tf](../../infra/main/ecs.tf)).
- **Spring Cloud AWS 4.2.2** is listed for Spring Boot 4.0.x; we verified it ourselves on 4.1.4
  ([AGENTS.md Section 4](../../AGENTS.md)).
- **[.trivyignore](../../.trivyignore) exceptions expire on 2027-03-20.** Each must then be fixed or renewed.

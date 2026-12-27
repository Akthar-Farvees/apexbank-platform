# infra/bootstrap

Applied **once, by a human, from a laptop**: the S3 bucket for Terraform state, the GitHub OIDC role
`apexbank-github-deploy` and the monthly cost budget (Task 3.1, [phase-3.md](../../docs/agent-prompts/phase-3.md)). The role has no permissions yet
and trusts only jobs in the `prod` GitHub environment of this repository, which is limited to `main`.

[archive.tf](archive.tf) also adopts the archive bucket `apexbank-archive-<account id>`, which was created by hand in the
console ([storage tiers](../../docs/data/storage-tiers.md)). Its first plan should read **5 to import, 0 to add, 0 to
change, 0 to destroy**. If it shows a change, correct `archive.tf` to match the console before applying.

[alerts.tf](alerts.tf) adopts the SNS topic `apexbank-alerts` of the CloudWatch alarms, also made by hand (1 more
import; adding the default tags is the only change to expect). Its email subscription is not managed by Terraform: it
is confirmed by hand and must survive every destroy.

## Apply

Needs Terraform 1.11 or later and a sign-in with `aws login`. From the repository root:

```bash
terraform -chdir=infra/bootstrap init
terraform -chdir=infra/bootstrap plan -var="budget_email=<your-email>" -out=bootstrap.tfplan
terraform -chdir=infra/bootstrap apply bootstrap.tfplan
terraform -chdir=infra/bootstrap output
```

`budget_email` receives the alerts of the 25 USD monthly budget (40% and 80% actual, 100% forecasted; credits are not
subtracted). It has no default and is not committed: pass it with `-var` on every `plan`. Applying the saved plan needs
no `-var`. A saved plan contains the address; `*.tfplan` is git-ignored.

Then put the `state_bucket_name` output into [`../main/backend.tf`](../main/backend.tf) and run
`terraform -chdir=infra/main init`.

The state of this folder stays in `terraform.tfstate` on the laptop (git-ignored). Keep that file: without it
Terraform no longer knows about these resources.

An AWS account can hold only one OIDC provider per URL. If the apply reports that the GitHub provider already exists,
stop and import it instead of creating a second one.

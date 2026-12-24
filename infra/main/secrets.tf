# Empty secrets only. There is deliberately no aws_secretsmanager_secret_version: the values are written by
# scripts/aws/put-secrets.sh, so they never enter Terraform or its state. Keys and readers: README.md.

locals {
  # Services with a database
  db_services = toset(["identity", "customer", "loan", "payment", "notification"])
  # Services that request service tokens
  client_services = toset(["loan", "payment"])

  secret_names = toset(concat(
    [for s in local.db_services : "apexbank/${s}/db"],
    ["apexbank/identity/jwt"],
    [for s in local.client_services : "apexbank/${s}/client"],
  ))
}

resource "aws_secretsmanager_secret" "app" {
  for_each = local.secret_names

  name = each.key

  # Deleted at once, so that "terraform destroy" followed by "apply" can reuse the name.
  recovery_window_in_days = 0
}

data "aws_caller_identity" "current" {}

data "aws_iam_policy_document" "ecs_tasks_trust" {
  statement {
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [data.aws_caller_identity.current.account_id]
    }
  }
}

# Execution role: what ECS itself needs to start a task. Images are public, so there is nothing for a registry.
resource "aws_iam_role" "task_execution" {
  name               = "apexbank-task-execution"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
}

data "aws_iam_policy_document" "task_execution" {
  statement {
    sid       = "WriteLogs"
    actions   = ["logs:CreateLogStream", "logs:PutLogEvents"]
    resources = ["${aws_cloudwatch_log_group.ecs.arn}:*"]
  }

  # Exactly the secrets in the "secrets" block of the db-init task definition
  statement {
    sid     = "InjectDbInitSecrets"
    actions = ["secretsmanager:GetSecretValue"]
    resources = concat(
      [aws_db_instance.main.master_user_secret[0].secret_arn],
      [for s in local.db_services : aws_secretsmanager_secret.app["apexbank/${s}/db"].arn],
    )
  }
}

resource "aws_iam_role_policy" "task_execution" {
  name   = "start-tasks"
  role   = aws_iam_role.task_execution.id
  policy = data.aws_iam_policy_document.task_execution.json
}

# Task roles: what the application may do. Each service reads only the secrets it needs.
locals {
  task_role_secrets = {
    # identity-service registers both service clients, so it needs their secrets too
    identity-service     = ["apexbank/identity/db", "apexbank/identity/jwt", "apexbank/loan/client", "apexbank/payment/client"]
    customer-service     = ["apexbank/customer/db"]
    loan-service         = ["apexbank/loan/db", "apexbank/loan/client"]
    payment-service      = ["apexbank/payment/db", "apexbank/payment/client"]
    notification-service = ["apexbank/notification/db"]
    api-gateway          = []
  }
}

resource "aws_iam_role" "task" {
  for_each = local.task_role_secrets

  name               = "apexbank-task-${each.key}"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
}

data "aws_iam_policy_document" "task" {
  for_each = { for service, secrets in local.task_role_secrets : service => secrets if length(secrets) > 0 }

  statement {
    actions   = ["secretsmanager:GetSecretValue"]
    resources = [for name in each.value : aws_secretsmanager_secret.app[name].arn]
  }
}

resource "aws_iam_role_policy" "task" {
  for_each = data.aws_iam_policy_document.task

  name   = "read-own-secrets"
  role   = aws_iam_role.task[each.key].id
  policy = each.value.json
}

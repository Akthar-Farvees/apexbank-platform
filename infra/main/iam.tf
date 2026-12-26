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

# Custom metrics (the aws profile of every service). PutMetricData has no resource-level permissions, so the
# namespace condition is what limits it.
data "aws_iam_policy_document" "task_metrics" {
  statement {
    actions   = ["cloudwatch:PutMetricData"]
    resources = ["*"]

    condition {
      test     = "StringEquals"
      variable = "cloudwatch:namespace"
      values   = ["ApexBank"]
    }
  }
}

resource "aws_iam_role_policy" "task_metrics" {
  for_each = aws_iam_role.task

  name   = "publish-metrics"
  role   = each.value.id
  policy = data.aws_iam_policy_document.task_metrics.json
}

# The notification queue. No service has any access to the dead-letter queue.
locals {
  send_notifications = ["sqs:SendMessage", "sqs:GetQueueUrl"]

  task_role_queue_actions = {
    loan-service    = local.send_notifications
    payment-service = local.send_notifications
    notification-service = [
      "sqs:ReceiveMessage",
      "sqs:DeleteMessage",
      "sqs:ChangeMessageVisibility",
      "sqs:GetQueueAttributes",
      "sqs:GetQueueUrl",
    ]
  }
}

data "aws_iam_policy_document" "task_queue" {
  for_each = local.task_role_queue_actions

  statement {
    actions   = each.value
    resources = [aws_sqs_queue.notifications.arn]
  }
}

resource "aws_iam_role_policy" "task_queue" {
  for_each = data.aws_iam_policy_document.task_queue

  name   = "notifications-queue"
  role   = aws_iam_role.task[each.key].id
  policy = each.value.json
}

# The CD workflow (.github/workflows/cd.yml). The role is made in ../bootstrap; this is all it may do.
data "aws_iam_role" "github_deploy" {
  name = "apexbank-github-deploy"
}

data "aws_iam_policy_document" "github_deploy" {
  # Neither action supports resource-level permissions, so AWS accepts only "*"
  statement {
    sid       = "TaskDefinitions"
    actions   = ["ecs:DescribeTaskDefinition", "ecs:RegisterTaskDefinition"]
    resources = ["*"]
  }

  # Lets a new revision keep its tags. Only while registering it, never to retag something that exists.
  statement {
    sid       = "TagNewTaskDefinitions"
    actions   = ["ecs:TagResource"]
    resources = ["arn:aws:ecs:ap-southeast-2:${data.aws_caller_identity.current.account_id}:task-definition/apexbank-*:*"]

    condition {
      test     = "StringEquals"
      variable = "ecs:CreateAction"
      values   = ["RegisterTaskDefinition"]
    }
  }

  statement {
    sid       = "DeployServices"
    actions   = ["ecs:UpdateService", "ecs:DescribeServices"]
    resources = [for service in aws_ecs_service.service : service.id]
  }

  # A new task definition revision names the roles its tasks run with
  statement {
    sid     = "PassTaskRoles"
    actions = ["iam:PassRole"]
    resources = concat(
      [for role in aws_iam_role.task : role.arn],
      [aws_iam_role.task_execution.arn],
    )

    condition {
      test     = "StringEquals"
      variable = "iam:PassedToService"
      values   = ["ecs-tasks.amazonaws.com"]
    }
  }
}

resource "aws_iam_role_policy" "github_deploy" {
  name   = "deploy-services"
  role   = data.aws_iam_role.github_deploy.name
  policy = data.aws_iam_policy_document.github_deploy.json
}

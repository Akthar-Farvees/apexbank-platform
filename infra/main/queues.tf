# Notifications from payment-service and loan-service to notification-service (aws profile). Who may send and
# receive is in iam.tf. A message received 3 times without being deleted moves to the dead-letter queue.

resource "aws_sqs_queue" "notifications_dlq" {
  name                       = "apexbank-notifications-dlq"
  message_retention_seconds  = 1209600 # 14 days
  visibility_timeout_seconds = 30
  sqs_managed_sse_enabled    = true
}

resource "aws_sqs_queue" "notifications" {
  name                       = "apexbank-notifications"
  message_retention_seconds  = 345600 # 4 days
  visibility_timeout_seconds = 30
  sqs_managed_sse_enabled    = true

  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.notifications_dlq.arn
    maxReceiveCount     = 3
  })
}

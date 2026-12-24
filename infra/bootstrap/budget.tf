variable "budget_email" {
  description = "Address that receives the budget alerts. Pass it with -var; do not commit it."
  type        = string
}

resource "aws_budgets_budget" "monthly" {
  name         = "apexbank-monthly"
  budget_type  = "COST"
  limit_amount = "25"
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  # Without this, credits cancel the cost and the alerts never fire.
  cost_types {
    include_credit = false
  }

  dynamic "notification" {
    for_each = [
      { threshold = 40, type = "ACTUAL" },
      { threshold = 80, type = "ACTUAL" },
      { threshold = 100, type = "FORECASTED" },
    ]

    content {
      comparison_operator        = "GREATER_THAN"
      threshold                  = notification.value.threshold
      threshold_type             = "PERCENTAGE"
      notification_type          = notification.value.type
      subscriber_email_addresses = [var.budget_email]
    }
  }
}

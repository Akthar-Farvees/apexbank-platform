# Alarms, dashboard and saved log searches (docs/observability/README.md). Made by hand in the console first (Phase 6);
# same names and values here.

# Made in ../bootstrap, with its hand-confirmed email subscription
data "aws_sns_topic" "alerts" {
  name = "apexbank-alerts"
}

resource "aws_cloudwatch_metric_alarm" "gateway_5xx" {
  alarm_name          = "apexbank-gateway-5xx"
  namespace           = "ApexBank"
  metric_name         = "http.server.requests.count"
  dimensions          = { application = local.gateway, outcome = "SERVER_ERROR" }
  statistic           = "Sum"
  period              = 300
  comparison_operator = "GreaterThanThreshold"
  threshold           = 5
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = [data.aws_sns_topic.alerts.arn]
  ok_actions          = [data.aws_sns_topic.alerts.arn]
}

resource "aws_cloudwatch_metric_alarm" "payment_memory" {
  alarm_name          = "apexbank-payment-memory"
  namespace           = "AWS/ECS"
  metric_name         = "MemoryUtilization"
  dimensions          = { ClusterName = aws_ecs_cluster.main.name, ServiceName = "payment-service" }
  statistic           = "Average"
  period              = 300
  comparison_operator = "GreaterThanThreshold"
  threshold           = 85
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = [data.aws_sns_topic.alerts.arn]
  ok_actions          = [data.aws_sns_topic.alerts.arn]
}

locals {
  # One entry per line of a widget: [namespace, metric, dimension name, value, ...]
  dashboard_widgets = [
    {
      title = "Heap used (bytes)"
      stat  = "Average"
      metrics = [for service in sort(keys(local.service_ports)) :
      ["ApexBank", "jvm.memory.used.value", "application", service]]
    },
    {
      title = "Process CPU (0-1)"
      stat  = "Average"
      metrics = [for service in sort(keys(local.service_ports)) :
      ["ApexBank", "process.cpu.usage.value", "application", service]]
    },
    {
      title = "Gateway requests by outcome"
      stat  = "Sum"
      metrics = [for outcome in ["SUCCESS", "CLIENT_ERROR", "SERVER_ERROR"] :
      ["ApexBank", "http.server.requests.count", "application", local.gateway, "outcome", outcome]]
    },
    {
      title = "Gateway p95 latency (ms)"
      stat  = "Maximum"
      metrics = [
        ["ApexBank", "http.server.requests.percentile.value", "application", local.gateway, "outcome", "SUCCESS"],
      ]
    },
    {
      title = "ECS CPU % (gateway, identity)"
      stat  = "Average"
      metrics = [for service in [local.gateway, "identity-service"] :
      ["AWS/ECS", "CPUUtilization", "ClusterName", aws_ecs_cluster.main.name, "ServiceName", service]]
    },
  ]
}

resource "aws_cloudwatch_dashboard" "overview" {
  dashboard_name = "apexbank-overview"

  # Two widgets a row on the 24-column grid
  dashboard_body = jsonencode({
    widgets = [for index, widget in local.dashboard_widgets : {
      type   = "metric"
      x      = (index % 2) * 12
      y      = floor(index / 2) * 6
      width  = 12
      height = 6
      properties = {
        title   = widget.title
        view    = "timeSeries"
        region  = "ap-southeast-2"
        stat    = widget.stat
        period  = 60
        metrics = widget.metrics
      }
    }]
  })
}

locals {
  # The services log JSON (ECS format) in the aws profile. Errors are matched on the raw text, flat or nested JSON.
  # A log stream is named <service>/<container>/<task id>.
  log_queries = {
    errors-by-service = <<-QUERY
      filter @message like /level":"ERROR"/
      | parse @logStream "*/*" as service_name, rest
      | stats count(*) as errors by service_name
      | sort errors desc
    QUERY
    last-20-errors    = <<-QUERY
      fields @timestamp, @logStream, message
      | filter @message like /level":"ERROR"/
      | sort @timestamp desc
      | limit 20
    QUERY
    # identity-service logs these two messages. AUTH_FAILED is only in the response, never in a log.
    failed-logins-per-5min = <<-QUERY
      filter @message like /Login (failed|refused)/
      | stats count(*) as failed_logins by bin(5m)
    QUERY
  }
}

resource "aws_cloudwatch_query_definition" "logs" {
  for_each = local.log_queries

  name            = "apexbank/${each.key}"
  log_group_names = [aws_cloudwatch_log_group.ecs.name]
  query_string    = trimspace(each.value)
}

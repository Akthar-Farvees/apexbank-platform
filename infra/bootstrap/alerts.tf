# Alert topic of the CloudWatch alarms (infra/main/observability.tf). It was created by hand in the console (Phase 6);
# the import block adopts it. It lives here, not in infra/main, so that "destroy" after a session never removes it.
#
# The email subscription is deliberately not managed by Terraform: it is confirmed by hand from the inbox, and it must
# survive every destroy. A recreated one would be silent until confirmed again.

import {
  to = aws_sns_topic.alerts
  id = "arn:aws:sns:ap-southeast-2:${data.aws_caller_identity.current.account_id}:apexbank-alerts"
}

resource "aws_sns_topic" "alerts" {
  name         = "apexbank-alerts"
  display_name = "ApexBank"

  lifecycle {
    prevent_destroy = true
  }
}

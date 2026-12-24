# Internet-facing, but its security group lets only CloudFront in (security_groups.tf). CloudFront does HTTPS; the
# hop to here is plain HTTP (ADR-0008).

resource "aws_lb" "main" {
  name               = "apexbank"
  load_balancer_type = "application"
  internal           = false
  subnets            = aws_subnet.public[*].id
  security_groups    = [aws_security_group.alb.id]

  drop_invalid_header_fields = true

  # Pass X-Forwarded-For on as CloudFront wrote it, with the client's address last. With the default ("append") the
  # last entry would be the CloudFront edge, and the gateway would rate-limit by edge instead of by client.
  xff_header_processing_mode = "preserve"
}

resource "aws_lb_target_group" "gateway" {
  name        = "apexbank-gateway"
  vpc_id      = aws_vpc.main.id
  target_type = "ip"
  protocol    = "HTTP"
  port        = local.service_ports[local.gateway]

  deregistration_delay = 30

  health_check {
    path                = "/actuator/health/readiness"
    matcher             = "200"
    interval            = 15
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.main.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.gateway.arn
  }
}

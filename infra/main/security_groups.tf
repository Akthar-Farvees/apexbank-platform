# AWS rejects group names that start with "sg-", hence "apexbank-sg-*".

resource "aws_security_group" "alb" {
  name        = "apexbank-sg-alb"
  description = "Load balancer"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "apexbank-sg-alb" }
}

resource "aws_security_group" "tasks" {
  name        = "apexbank-sg-tasks"
  description = "ECS tasks"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "apexbank-sg-tasks" }
}

resource "aws_security_group" "db" {
  name        = "apexbank-sg-db"
  description = "PostgreSQL, reachable from the ECS tasks only"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "apexbank-sg-db" }
}

# HTTPS out: image pulls (GHCR) and AWS APIs such as Secrets Manager.
resource "aws_vpc_security_group_egress_rule" "tasks_https" {
  security_group_id = aws_security_group.tasks.id
  description       = "HTTPS to the internet through the NAT instance"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

resource "aws_vpc_security_group_egress_rule" "tasks_db" {
  security_group_id            = aws_security_group.tasks.id
  description                  = "PostgreSQL"
  referenced_security_group_id = aws_security_group.db.id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
}

resource "aws_vpc_security_group_ingress_rule" "db_from_tasks" {
  security_group_id            = aws_security_group.db.id
  description                  = "PostgreSQL from the ECS tasks"
  referenced_security_group_id = aws_security_group.tasks.id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
}

# Service Connect: the tasks call each other on the service ports (services.tf).
resource "aws_vpc_security_group_ingress_rule" "tasks_self" {
  for_each = local.service_ports

  security_group_id            = aws_security_group.tasks.id
  description                  = "${each.key} from the ECS tasks"
  referenced_security_group_id = aws_security_group.tasks.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_egress_rule" "tasks_self" {
  for_each = local.service_ports

  security_group_id            = aws_security_group.tasks.id
  description                  = "To ${each.key}"
  referenced_security_group_id = aws_security_group.tasks.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

# The addresses CloudFront calls origins from. It covers every CloudFront distribution, not only ours.
data "aws_ec2_managed_prefix_list" "cloudfront" {
  name = "com.amazonaws.global.cloudfront.origin-facing"
}

resource "aws_vpc_security_group_ingress_rule" "alb_from_cloudfront" {
  security_group_id = aws_security_group.alb.id
  description       = "HTTP from CloudFront only"
  prefix_list_id    = data.aws_ec2_managed_prefix_list.cloudfront.id
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
}

resource "aws_vpc_security_group_egress_rule" "alb_to_gateway" {
  security_group_id            = aws_security_group.alb.id
  description                  = "To the gateway"
  referenced_security_group_id = aws_security_group.tasks.id
  ip_protocol                  = "tcp"
  from_port                    = local.service_ports[local.gateway]
  to_port                      = local.service_ports[local.gateway]
}

resource "aws_vpc_security_group_ingress_rule" "tasks_from_alb" {
  security_group_id            = aws_security_group.tasks.id
  description                  = "Gateway port from the load balancer"
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = local.service_ports[local.gateway]
  to_port                      = local.service_ports[local.gateway]
}

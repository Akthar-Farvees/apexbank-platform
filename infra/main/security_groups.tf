# AWS rejects group names that start with "sg-", hence "apexbank-sg-*".

# Rules are added in Task 3.4.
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

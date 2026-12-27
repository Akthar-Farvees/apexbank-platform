# The six services. Names and ports are those of deploy/local/docker-compose.yml, so service URLs do not change.

locals {
  service_ports = {
    api-gateway          = 8080
    identity-service     = 8081
    customer-service     = 8082
    loan-service         = 8083
    payment-service      = 8084
    notification-service = 8085
  }

  gateway = "api-gateway"

  notifications_queue = aws_sqs_queue.notifications.name

  url = { for name, port in local.service_ports : name => "http://${name}:${port}" }

  jwks_uri = "${local.url["identity-service"]}/.well-known/jwks.json"

  # Nothing secret here: each service reads its secrets itself, with its task role (application-aws.yml).
  service_environment = {
    api-gateway = {
      IDENTITY_SERVICE_URL     = local.url["identity-service"]
      CUSTOMER_SERVICE_URL     = local.url["customer-service"]
      LOAN_SERVICE_URL         = local.url["loan-service"]
      PAYMENT_SERVICE_URL      = local.url["payment-service"]
      NOTIFICATION_SERVICE_URL = local.url["notification-service"]
      IDENTITY_JWKS_URI        = local.jwks_uri
      # The load balancer is in the VPC; X-Forwarded-For is believed only from there (alb.tf).
      GATEWAY_TRUSTED_PROXIES = local.vpc_cidr
    }
    identity-service = {
      DB_POOL_SIZE = "5"
      JWT_KEY_ID   = var.jwt_key_id
    }
    customer-service = {
      DB_POOL_SIZE      = "5"
      IDENTITY_JWKS_URI = local.jwks_uri
    }
    loan-service = {
      DB_POOL_SIZE             = "5"
      IDENTITY_JWKS_URI        = local.jwks_uri
      IDENTITY_SERVICE_URL     = local.url["identity-service"]
      CUSTOMER_SERVICE_URL     = local.url["customer-service"]
      PAYMENT_SERVICE_URL      = local.url["payment-service"]
      NOTIFICATION_SERVICE_URL = local.url["notification-service"]
      NOTIFICATIONS_QUEUE      = local.notifications_queue
    }
    payment-service = {
      DB_POOL_SIZE             = "5"
      IDENTITY_JWKS_URI        = local.jwks_uri
      IDENTITY_SERVICE_URL     = local.url["identity-service"]
      NOTIFICATION_SERVICE_URL = local.url["notification-service"]
      NOTIFICATIONS_QUEUE      = local.notifications_queue
    }
    notification-service = {
      DB_POOL_SIZE        = "5"
      IDENTITY_JWKS_URI   = local.jwks_uri
      NOTIFICATIONS_QUEUE = local.notifications_queue
    }
  }

  capacity_provider = var.use_spot ? "FARGATE_SPOT" : "FARGATE"
}

resource "aws_ecs_cluster_capacity_providers" "main" {
  cluster_name       = aws_ecs_cluster.main.name
  capacity_providers = ["FARGATE", "FARGATE_SPOT"]
}

resource "aws_service_discovery_http_namespace" "main" {
  name = "apexbank"
}

resource "aws_ecs_task_definition" "service" {
  for_each = local.service_ports

  family                   = "apexbank-${each.key}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 256
  memory                   = 1024
  execution_role_arn       = aws_iam_role.task_execution.arn
  task_role_arn            = aws_iam_role.task[each.key].arn

  container_definitions = jsonencode([merge(
    {
      name      = each.key
      image     = "ghcr.io/akthar-farvees/apexbank-${each.key}@${var.image_digests[each.key]}"
      essential = true

      portMappings = [{
        name          = each.key
        containerPort = each.value
        protocol      = "tcp"
      }]

      environment = [for name, value in merge(
        { SPRING_PROFILES_ACTIVE = "aws", AWS_REGION = "ap-southeast-2" },
        local.service_environment[each.key],
      ) : { name = name, value = value }]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.ecs.name
          "awslogs-region"        = "ap-southeast-2"
          "awslogs-stream-prefix" = each.key
        }
      }
    },
    # The load balancer checks the gateway. The others need their own check, so that a deployment of a service
    # that never becomes healthy is rolled back.
    { for key, check in {
      healthCheck = {
        command     = ["CMD", "wget", "-q", "-O", "/dev/null", "http://127.0.0.1:${each.value}/actuator/health/liveness"]
        interval    = 30
        timeout     = 5
        retries     = 3
        startPeriod = 180
      }
    } : key => check if each.key != local.gateway },
  )])
}

resource "aws_ecs_service" "service" {
  for_each = local.service_ports

  name            = each.key
  cluster         = aws_ecs_cluster.main.id
  task_definition = aws_ecs_task_definition.service[each.key].arn
  desired_count   = 1

  capacity_provider_strategy {
    capacity_provider = local.capacity_provider
    weight            = 1
  }
  # Lets a change of use_spot update the service in place instead of replacing it
  force_new_deployment = true

  health_check_grace_period_seconds = 180

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  network_configuration {
    subnets          = aws_subnet.private[*].id
    security_groups  = [aws_security_group.tasks.id]
    assign_public_ip = false
  }

  # The gateway only calls others. It registers no endpoint, so no Service Connect proxy sits between the load
  # balancer and the application, and the gateway sees the load balancer's address as its peer (rate limits).
  service_connect_configuration {
    enabled   = true
    namespace = aws_service_discovery_http_namespace.main.arn

    dynamic "service" {
      for_each = each.key == local.gateway ? [] : [each.value]

      content {
        port_name      = each.key
        discovery_name = each.key

        client_alias {
          dns_name = each.key
          port     = service.value
        }
      }
    }
  }

  dynamic "load_balancer" {
    for_each = each.key == local.gateway ? [each.value] : []

    content {
      target_group_arn = aws_lb_target_group.gateway.arn
      container_name   = each.key
      container_port   = load_balancer.value
    }
  }

  # After the first apply the CD workflow registers new revisions and deploys them, and autoscaling sets the number
  # of tasks (autoscaling.tf).
  lifecycle {
    ignore_changes = [task_definition, desired_count]
  }

  # A task needs its permissions, the NAT route to pull its image, and the listener for the target group.
  depends_on = [
    aws_ecs_cluster_capacity_providers.main,
    aws_iam_role_policy.task,
    aws_iam_role_policy.task_queue,
    aws_iam_role_policy.task_execution,
    aws_lb_listener.http,
    aws_route_table_association.private,
    aws_vpc_security_group_egress_rule.tasks_db,
    aws_vpc_security_group_egress_rule.tasks_https,
    aws_vpc_security_group_egress_rule.tasks_self,
    module.fck_nat,
  ]
}

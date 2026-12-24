resource "aws_ecs_cluster" "main" {
  name = "apexbank"
}

resource "aws_cloudwatch_log_group" "ecs" {
  name              = "/ecs/apexbank"
  retention_in_days = 7
}

locals {
  # The pin file is the only place where the image is written down. ECR Public mirrors the same digest and, unlike
  # Docker Hub, does not throttle the single NAT address.
  postgres_pin = regex(
    "(?m)^FROM (postgres:\\S+) AS postgres$",
    file("${path.module}/../../deploy/base-images/Dockerfile"),
  )[0]
  postgres_image = "public.ecr.aws/docker/library/${local.postgres_pin}"

  # Creates each service's login role and database. Safe to run again: it then only resets the passwords to the
  # values in Secrets Manager. The GRANT is needed because the RDS master user is not a superuser, and PostgreSQL 16
  # lets it create a database owned by a role only when it is a member of that role. terse keeps statements, and so
  # passwords, out of error messages.
  db_init_script = <<-SCRIPT
    set -eu
    for service in ${join(" ", local.db_services)}; do
      variable="$(echo "$service" | tr a-z A-Z)_DB_PASSWORD"
      psql -X --quiet -v ON_ERROR_STOP=1 -v VERBOSITY=terse \
        -v db="$${service}_db" -v user="$${service}_user" -v variable="$variable" <<'SQL'
    \getenv password :variable
    SELECT format('CREATE ROLE %I LOGIN', :'user')
      WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'user') \gexec
    ALTER ROLE :"user" PASSWORD :'password';
    GRANT :"user" TO CURRENT_USER;
    SELECT format('CREATE DATABASE %I OWNER %I', :'db', :'user')
      WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'db') \gexec
    REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
    SQL
      echo "ready: $${service}_db"
    done
  SCRIPT
}

# One-off task, started by hand with "aws ecs run-task" (README.md).
resource "aws_ecs_task_definition" "db_init" {
  family                   = "apexbank-db-init"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 256
  memory                   = 512
  execution_role_arn       = aws_iam_role.task_execution.arn

  container_definitions = jsonencode([{
    name       = "db-init"
    image      = local.postgres_image
    essential  = true
    user       = "postgres"
    entryPoint = ["/bin/sh", "-c"]
    command    = [local.db_init_script]

    environment = [
      { name = "PGHOST", value = aws_db_instance.main.address },
      { name = "PGDATABASE", value = "postgres" },
      { name = "PGSSLMODE", value = "require" },
      { name = "PGCONNECT_TIMEOUT", value = "10" },
    ]

    # "<secret ARN>:<JSON key>::"
    secrets = concat(
      [
        { name = "PGUSER", valueFrom = "${aws_db_instance.main.master_user_secret[0].secret_arn}:username::" },
        { name = "PGPASSWORD", valueFrom = "${aws_db_instance.main.master_user_secret[0].secret_arn}:password::" },
      ],
      [for s in local.db_services : {
        name      = "${upper(s)}_DB_PASSWORD"
        valueFrom = "${aws_secretsmanager_secret.app["apexbank/${s}/db"].arn}:spring.datasource.password::"
      }],
    )

    logConfiguration = {
      logDriver = "awslogs"
      options = {
        "awslogs-group"         = aws_cloudwatch_log_group.ecs.name
        "awslogs-region"        = "ap-southeast-2"
        "awslogs-stream-prefix" = "db-init"
      }
    }
  }])

  depends_on = [aws_iam_role_policy.task_execution]
}

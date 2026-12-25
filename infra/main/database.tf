resource "aws_db_subnet_group" "main" {
  name       = "apexbank-db"
  subnet_ids = aws_subnet.private[*].id
}

resource "aws_db_parameter_group" "main" {
  name   = "apexbank-postgres16"
  family = "postgres16"

  parameter {
    name         = "rds.force_ssl"
    value        = "1"
    apply_method = "pending-reboot" # what RDS reports back; without it every plan shows a change
  }
}

resource "aws_db_instance" "main" {
  identifier     = "apexbank-db"
  engine         = "postgres"
  engine_version = "16"
  instance_class = "db.t4g.micro"

  allocated_storage = 20
  storage_type      = "gp3"
  storage_encrypted = true

  # RDS creates the master password and keeps it in Secrets Manager, so it is never in Terraform.
  username                    = "apexbank_admin"
  manage_master_user_password = true

  multi_az               = false
  publicly_accessible    = false
  db_subnet_group_name   = aws_db_subnet_group.main.name
  vpc_security_group_ids = [aws_security_group.db.id]
  parameter_group_name   = aws_db_parameter_group.main.name

  backup_retention_period = 1

  # Student project: "terraform destroy" must work and leave nothing that bills.
  deletion_protection = false
  skip_final_snapshot = true
}

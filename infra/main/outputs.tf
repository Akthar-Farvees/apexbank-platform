output "vpc_id" {
  description = "VPC ID."
  value       = aws_vpc.main.id
}

output "public_subnet_ids" {
  description = "Public subnet IDs."
  value       = aws_subnet.public[*].id
}

output "private_subnet_ids" {
  description = "Private subnet IDs."
  value       = aws_subnet.private[*].id
}

output "alb_security_group_id" {
  description = "Security group of the load balancer."
  value       = aws_security_group.alb.id
}

output "tasks_security_group_id" {
  description = "Security group of the ECS tasks."
  value       = aws_security_group.tasks.id
}

output "db_security_group_id" {
  description = "Security group of the database."
  value       = aws_security_group.db.id
}

output "db_endpoint" {
  description = "Database endpoint (host:port)."
  value       = aws_db_instance.main.endpoint
}

output "db_master_secret_arn" {
  description = "Secrets Manager secret holding the master password (the ARN only)."
  value       = aws_db_instance.main.master_user_secret[0].secret_arn
}

output "ecs_cluster_name" {
  description = "ECS cluster."
  value       = aws_ecs_cluster.main.name
}

output "db_init_task_family" {
  description = "Task definition family of the one-off database setup."
  value       = aws_ecs_task_definition.db_init.family
}

output "log_group_name" {
  description = "CloudWatch log group of the ECS tasks."
  value       = aws_cloudwatch_log_group.ecs.name
}

output "alb_dns_name" {
  description = "Load balancer name. Only CloudFront can reach it, so a direct request times out."
  value       = aws_lb.main.dns_name
}

output "app_url" {
  description = "Public URL of the application (HTTPS, through CloudFront)."
  value       = "https://${aws_cloudfront_distribution.main.domain_name}"
}

output "notifications_queue_url" {
  description = "URL of the notification queue."
  value       = aws_sqs_queue.notifications.url
}

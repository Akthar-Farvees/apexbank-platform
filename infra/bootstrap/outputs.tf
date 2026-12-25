output "state_bucket_name" {
  description = "S3 bucket for the Terraform state of infra/main."
  value       = aws_s3_bucket.state.bucket
}

output "github_deploy_role_arn" {
  description = "IAM role that GitHub Actions assumes from the prod environment."
  value       = aws_iam_role.github_deploy.arn
}

output "archive_bucket_name" {
  description = "S3 bucket for statements and audit exports, tiered by age."
  value       = aws_s3_bucket.archive.bucket
}

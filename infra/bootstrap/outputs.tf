output "state_bucket_name" {
  description = "S3 bucket for the Terraform state of infra/main."
  value       = aws_s3_bucket.state.bucket
}

output "github_deploy_role_arn" {
  description = "IAM role that GitHub Actions assumes from the prod environment."
  value       = aws_iam_role.github_deploy.arn
}

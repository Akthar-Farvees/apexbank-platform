data "aws_caller_identity" "current" {}

# Terraform state for infra/main.
resource "aws_s3_bucket" "state" {
  bucket = "apexbank-tfstate-${data.aws_caller_identity.current.account_id}"

  lifecycle {
    prevent_destroy = true
  }
}

resource "aws_s3_bucket_versioning" "state" {
  bucket = aws_s3_bucket.state.id

  versioning_configuration {
    status = "Enabled"
  }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "state" {
  bucket = aws_s3_bucket.state.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_public_access_block" "state" {
  bucket = aws_s3_bucket.state.id

  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# Lets GitHub Actions get short-lived AWS credentials, so no access keys are stored in GitHub.
resource "aws_iam_openid_connect_provider" "github" {
  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
}

data "aws_iam_policy_document" "github_deploy_trust" {
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]

    principals {
      type        = "Federated"
      identifiers = [aws_iam_openid_connect_provider.github.arn]
    }

    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }

    # Only jobs in the "prod" environment of this repository. The repository uses GitHub's immutable
    # subject format, so the owner and repository IDs are part of the value (case-sensitive).
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values   = ["repo:Akthar-Farvees@90097439/apexbank-platform@1489749495:environment:prod"]
    }
  }
}

# No permissions yet: they are added with the resources that need them.
resource "aws_iam_role" "github_deploy" {
  name               = "apexbank-github-deploy"
  assume_role_policy = data.aws_iam_policy_document.github_deploy_trust.json
}

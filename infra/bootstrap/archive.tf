# Archive bucket for monthly statements and audit exports (docs/data/storage-tiers.md). It was created by hand in the
# AWS Console (Phase 5); the import blocks adopt it, and the resources below describe what was set there. If a plan
# shows a change, correct this file to match the console.

locals {
  archive_bucket_name = "apexbank-archive-${data.aws_caller_identity.current.account_id}"
}

import {
  to = aws_s3_bucket.archive
  id = local.archive_bucket_name
}

resource "aws_s3_bucket" "archive" {
  bucket = local.archive_bucket_name

  lifecycle {
    prevent_destroy = true
  }
}

import {
  to = aws_s3_bucket_versioning.archive
  id = local.archive_bucket_name
}

resource "aws_s3_bucket_versioning" "archive" {
  bucket = aws_s3_bucket.archive.id

  versioning_configuration {
    status = "Enabled"
  }
}

import {
  to = aws_s3_bucket_server_side_encryption_configuration.archive
  id = local.archive_bucket_name
}

resource "aws_s3_bucket_server_side_encryption_configuration" "archive" {
  bucket = aws_s3_bucket.archive.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

import {
  to = aws_s3_bucket_public_access_block.archive
  id = local.archive_bucket_name
}

resource "aws_s3_bucket_public_access_block" "archive" {
  bucket = aws_s3_bucket.archive.id

  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

import {
  to = aws_s3_bucket_lifecycle_configuration.archive
  id = local.archive_bucket_name
}

resource "aws_s3_bucket_lifecycle_configuration" "archive" {
  bucket = aws_s3_bucket.archive.id

  rule {
    id     = "tiering"
    status = "Enabled"

    # The whole bucket
    filter {}

    transition {
      days          = 30
      storage_class = "STANDARD_IA"
    }

    transition {
      days          = 90
      storage_class = "GLACIER"
    }

    # 7 years. On a versioned bucket this adds a delete marker; the data goes 30 days later (below).
    expiration {
      days = 2555
    }

    noncurrent_version_expiration {
      noncurrent_days = 30
    }
  }

  # Versioning first: the rule for noncurrent versions depends on it
  depends_on = [aws_s3_bucket_versioning.archive]
}

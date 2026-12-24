terraform {
  backend "s3" {
    # Set to the state_bucket_name output of infra/bootstrap.
    bucket       = "apexbank-tfstate-486017980321"
    key          = "main/terraform.tfstate"
    region       = "ap-southeast-2"
    encrypt      = true
    use_lockfile = true
  }
}

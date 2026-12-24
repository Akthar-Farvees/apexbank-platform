variable "use_spot" {
  description = "Run the services on FARGATE_SPOT. Set to false for FARGATE if the Free plan refuses Spot."
  type        = bool
  default     = true
}

variable "image_digests" {
  description = "Image digest of each service. Written to images.auto.tfvars.json by scripts/aws/image-digests.sh."
  type        = map(string)

  validation {
    condition = (
      length(setsubtract(
        ["api-gateway", "identity-service", "customer-service", "loan-service", "payment-service", "notification-service"],
        keys(var.image_digests),
      )) == 0 &&
      alltrue([for d in values(var.image_digests) : can(regex("^sha256:[0-9a-f]{64}$", d))])
    )
    error_message = "image_digests needs a sha256:<64 hex> digest for each of the six services (run scripts/aws/image-digests.sh)."
  }
}

variable "jwt_key_id" {
  description = "Key id (kid) of the JWT signing key. Not secret."
  type        = string
  default     = "apexbank-aws-1"
}

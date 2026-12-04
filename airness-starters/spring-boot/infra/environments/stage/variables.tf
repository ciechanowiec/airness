variable "region" {
  description = "The AWS region the environment runs in, the one the bootstrap root used."
  type        = string
  default     = "eu-central-1"
}

variable "image_digest" {
  description = "The digest of the application image to run, which the release workflow passes."
  type        = string
}

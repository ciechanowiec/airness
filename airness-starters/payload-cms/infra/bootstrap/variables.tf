variable "region" {
  description = "The AWS region the environments run in."
  type        = string
  default     = "eu-central-1"
}

variable "name" {
  description = "The name of the application, which the environments name their resources after."
  type        = string
  default     = "starter"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{0,24}[a-z0-9]$", var.name))
    error_message = "The name is 2 to 26 lowercase letters, digits and hyphens, beginning with a letter."
  }
}

variable "github_owner" {
  description = "The GitHub user or organization that owns the repository of the application."
  type        = string
}

variable "github_repository" {
  description = "The name of the GitHub repository of the application."
  type        = string
  default     = "starter"
}

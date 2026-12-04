variable "name" {
  description = "The name of the application, which every resource name begins with, followed by the environment."
  type        = string

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{0,24}[a-z0-9]$", var.name))
    error_message = "The name is 2 to 26 lowercase letters, digits and hyphens, beginning with a letter."
  }
}

variable "environment" {
  description = "The name of the environment, such as stage or prod, which follows the application name."
  type        = string

  validation {
    condition     = can(regex("^[a-z]{2,5}$", var.environment))
    error_message = "The environment is 2 to 5 lowercase letters."
  }
}

variable "region" {
  description = "The AWS region the environment runs in."
  type        = string
}

variable "domain" {
  description = "The host name the application is served at, such as app.example.com."
  type        = string
}

variable "alarm_email" {
  description = "The address that receives the alarms and the budget alerts."
  type        = string
}

variable "monthly_budget" {
  description = "The monthly cost in US dollars above which the budget alerts."
  type        = number
}

variable "desired_count" {
  description = "How many tasks of the application run at once."
  type        = number
}

variable "task_cpu" {
  description = "The CPU units of one task, shared by its containers."
  type        = number
}

variable "task_memory" {
  description = "The memory of one task in MiB, shared by its containers."
  type        = number
}

variable "database_instance_class" {
  description = "The instance class of the database."
  type        = string
}

variable "database_multi_az" {
  description = "Whether the database keeps a standby in a second availability zone."
  type        = bool
}

variable "image_digest" {
  description = "The digest of the application image in the ECR repository named after the application."
  type        = string

  validation {
    condition     = can(regex("^sha256:[0-9a-f]{64}$", var.image_digest))
    error_message = "The image digest is sha256: followed by 64 hexadecimal digits."
  }
}

variable "dns_ready" {
  description = "Whether the DNS records the first apply names are in place, so certificates and email verify."
  type        = bool
}

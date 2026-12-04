# One whole environment of the application: its network, edge, load balancer, containers, database, storage,
# sign-in, email and alarms. Every resource that needs an issued certificate or a verified email identity waits
# for dns_ready, so the first apply creates what the DNS records are read from, and the second the rest.

data "aws_caller_identity" "current" {}

# The bootstrap root creates the repository, named after the application, and the release workflow pushes to it.
data "aws_ecr_repository" "app" {
  name = var.name
}

locals {
  # At most 32 characters, the longest name a load balancer and a target group take. The deploy role of each
  # environment reaches only the resources whose names begin with it.
  prefix           = "${var.name}-${var.environment}"
  account_id       = data.aws_caller_identity.current.account_id
  zones            = ["${var.region}a", "${var.region}b"]
  origin           = "https://${var.domain}"
  mail_from        = "no-reply@${var.domain}"
  mail_from_domain = "mail.${var.domain}"
  database_name    = replace(var.name, "-", "_")
  database_user    = "application"
  # The certificate authorities of Amazon RDS, which the Dockerfile copies into the image.
  database_ca = "/application/certs/rds-global-bundle.pem"
  # Created by the bootstrap root: every role of an environment is held within it.
  boundary_arn = "arn:aws:iam::${local.account_id}:policy/${local.prefix}-workload-boundary"
  role_path    = "/${var.name}/"

  container_port = 8080
  health_path    = "/actuator/health/readiness"
  # The application rewrites the address of every static file to carry a hash of its content, so the edge may
  # keep these for as long as the application tells browsers to.
  static_paths = ["/css/*", "/js/*", "/icons/*", "/images/*"]
}

output "region" {
  description = "The AWS region the environments run in."
  value       = var.region
}

output "state_bucket" {
  description = "The bucket the environments keep their state in."
  value       = aws_s3_bucket.state.bucket
}

output "ecr_repository_url" {
  description = "The repository the release workflow pushes the application image to."
  value       = aws_ecr_repository.app.repository_url
}

output "deploy_role_arns" {
  description = "The role the release workflow assumes from GitHub Actions in each environment, by its name."
  value       = { for environment, role in aws_iam_role.deploy : environment => role.arn }
}

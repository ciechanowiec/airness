output "dns_records" {
  description = "The records to add at the DNS host of the domain."
  value       = module.app.dns_records
}

output "url" {
  description = "The address the application is served at."
  value       = module.app.url
}

output "user_pool_id" {
  description = "The Cognito user pool people are created in."
  value       = module.app.user_pool_id
}

output "database_identifier" {
  description = "The identifier of the database instance."
  value       = module.app.database_identifier
}

output "cluster" {
  description = "The ECS cluster the application runs in."
  value       = module.app.cluster
}

output "service" {
  description = "The ECS service of the application."
  value       = module.app.service
}

output "serving" {
  description = "Whether the environment runs the application, which the release workflow smoke-tests only then."
  value       = module.app.serving
}

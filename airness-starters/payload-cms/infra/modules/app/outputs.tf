locals {
  certificate_records = distinct([
    for option in concat(
      tolist(aws_acm_certificate.edge.domain_validation_options),
      tolist(aws_acm_certificate.origin.domain_validation_options),
    ) : { name = option.resource_record_name, type = option.resource_record_type, value = option.resource_record_value }
  ])

  dkim_records = [
    for token in aws_sesv2_email_identity.main.dkim_signing_attributes[0].tokens :
    { name = "${token}._domainkey.${var.domain}", type = "CNAME", value = "${token}.dkim.amazonses.com" }
  ]

  mail_from_records = [
    { name = local.mail_from_domain, type = "MX", value = "10 feedback-smtp.${var.region}.amazonses.com" },
    { name = local.mail_from_domain, type = "TXT", value = "v=spf1 include:amazonses.com ~all" },
  ]

  # Known only once dns_ready has created the distribution.
  host_records = [
    for distribution in aws_cloudfront_distribution.main :
    { name = var.domain, type = "CNAME", value = distribution.domain_name }
  ]
}

output "dns_records" {
  description = "The records to add at the DNS host of the domain."
  value       = concat(local.certificate_records, local.dkim_records, local.mail_from_records, local.host_records)
}

output "url" {
  description = "The address the application is served at."
  value       = local.origin
}

output "user_pool_id" {
  description = "The Cognito user pool people are created in."
  value       = aws_cognito_user_pool.main.id
}

output "database_identifier" {
  description = "The identifier of the database instance."
  value       = aws_db_instance.main.identifier
}

output "cluster" {
  description = "The ECS cluster the application runs in."
  value       = aws_ecs_cluster.main.name
}

output "service" {
  description = "The ECS service of the application."
  value       = local.prefix
}

output "serving" {
  description = "Whether the environment runs the application, which it does once dns_ready is set."
  value       = var.dns_ready
}

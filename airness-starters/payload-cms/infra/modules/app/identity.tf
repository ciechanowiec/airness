# Amazon Cognito signs people in. Nobody signs themselves up: an administrator creates each person, whose address
# the application trusts only once it is marked verified, and puts them in the group of their role.

resource "aws_cognito_user_pool" "main" {
  name                     = local.prefix
  deletion_protection      = "ACTIVE"
  username_attributes      = ["email"]
  auto_verified_attributes = ["email"]
  mfa_configuration        = "OPTIONAL"

  username_configuration {
    case_sensitive = false
  }

  admin_create_user_config {
    allow_admin_create_user_only = true
  }

  password_policy {
    minimum_length                   = 14
    require_lowercase                = true
    require_uppercase                = true
    require_numbers                  = true
    require_symbols                  = true
    temporary_password_validity_days = 3
  }

  software_token_mfa_configuration {
    enabled = true
  }

  account_recovery_setting {
    recovery_mechanism {
      name     = "verified_email"
      priority = 1
    }
  }

  # Cognito sends its invitations and codes through the application's SES identity once DNS has verified it,
  # and through its own limited sender before.
  email_configuration {
    email_sending_account = var.dns_ready ? "DEVELOPER" : "COGNITO_DEFAULT"
    source_arn            = var.dns_ready ? aws_sesv2_email_identity.main.arn : null
    from_email_address    = var.dns_ready ? local.mail_from : null
    configuration_set     = var.dns_ready ? aws_sesv2_configuration_set.main.configuration_set_name : null
  }

  depends_on = [aws_sesv2_email_identity_policy.cognito]
}

# A prefix domain must be unique in the region across every AWS account, hence the random suffix.
resource "random_id" "sign_in_domain" {
  byte_length = 4
}

resource "aws_cognito_user_pool_domain" "main" {
  domain       = "${local.prefix}-${random_id.sign_in_domain.hex}"
  user_pool_id = aws_cognito_user_pool.main.id
}

resource "aws_cognito_user_pool_client" "app" {
  name                                 = local.prefix
  user_pool_id                         = aws_cognito_user_pool.main.id
  generate_secret                      = true
  allowed_oauth_flows_user_pool_client = true
  allowed_oauth_flows                  = ["code"]
  allowed_oauth_scopes                 = ["openid", "email", "profile"]
  supported_identity_providers         = ["COGNITO"]
  callback_urls                        = ["${local.origin}/api/users/oidc/callback"]
  logout_urls                          = ["${local.origin}/"]
  explicit_auth_flows                  = ["ALLOW_REFRESH_TOKEN_AUTH"]
  prevent_user_existence_errors        = "ENABLED"
  enable_token_revocation              = true
  # The application renews a session against the pool every 5 minutes, and a session lasts 8 hours at most.
  access_token_validity  = 5
  id_token_validity      = 5
  refresh_token_validity = 8

  token_validity_units {
    access_token  = "minutes"
    id_token      = "minutes"
    refresh_token = "hours"
  }
}

resource "aws_cognito_user_group" "roles" {
  for_each     = toset(["admin", "editor"])
  name         = each.key
  user_pool_id = aws_cognito_user_pool.main.id
  description  = "People with the ${each.key} role of the application."
}

locals {
  oidc_issuer     = "https://cognito-idp.${var.region}.amazonaws.com/${aws_cognito_user_pool.main.id}"
  oidc_logout_url = "https://${aws_cognito_user_pool_domain.main.domain}.auth.${var.region}.amazoncognito.com/logout"
}

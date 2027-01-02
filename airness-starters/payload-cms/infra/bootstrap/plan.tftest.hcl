# Plans the whole bootstrap root, as a new account is given it.
# The AWS provider is the real one, because a mock answers values a new account only knows once they are applied. It holds
# no account, so the test asks nothing of AWS, and the data sources that would ask get their answers here.

provider "aws" {
  region                      = "eu-central-1"
  max_retries                 = 1
  access_key                  = "none"
  secret_key                  = "none"
  skip_credentials_validation = true
  skip_metadata_api_check     = true
  skip_requesting_account_id  = true
}

override_data {
  target = data.aws_caller_identity.current
  values = { account_id = "123456789012" }
}

variables {
  github_owner = "example"
}

run "bootstrap_plans_whole" {
  command = plan
}

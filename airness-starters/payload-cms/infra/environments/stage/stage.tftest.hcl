# Plans the whole stage environment with the values its configuration sets.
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

provider "aws" {
  alias                       = "us_east_1"
  region                      = "us-east-1"
  max_retries                 = 1
  access_key                  = "none"
  secret_key                  = "none"
  skip_credentials_validation = true
  skip_metadata_api_check     = true
  skip_requesting_account_id  = true
}

override_data {
  target = module.app.data.aws_caller_identity.current
  values = { account_id = "123456789012" }
}

override_data {
  target = module.app.data.aws_ecr_repository.app
  values = { repository_url = "123456789012.dkr.ecr.eu-central-1.amazonaws.com/app" }
}

override_data {
  target = module.app.data.aws_cloudfront_response_headers_policy.security
  values = { id = "67f7725c-6f97-4210-82d7-5512b31e9d03" }
}

override_data {
  target = module.app.data.aws_ec2_managed_prefix_list.cloudfront
  values = { id = "pl-0123456789abcdef0" }
}

mock_provider "random" {}

variables {
  image_digest = "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
}

run "stage_plans_whole" {
  command = plan
}

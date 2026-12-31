# Plans the whole bootstrap root, and proves whom its deploy roles trust. The providers are mocked, so the test asks
# nothing of AWS.

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_iam_openid_connect_provider" {
    defaults = { arn = "arn:aws:iam::123456789012:oidc-provider/token.actions.githubusercontent.com" }
  }
  mock_resource "aws_iam_policy" {
    defaults = { arn = "arn:aws:iam::123456789012:policy/mock" }
  }
  mock_resource "aws_ecr_repository" {
    defaults = { arn = "arn:aws:ecr:eu-central-1:123456789012:repository/mock" }
  }
  mock_resource "aws_s3_bucket" {
    defaults = { arn = "arn:aws:s3:::mock" }
  }
}

variables {
  github_owner = "example"
}

run "bootstrap_plans_whole" {
  command = plan
}

run "only_jobs_of_an_environment_assume_its_deploy_role" {
  command = plan

  assert {
    condition = {
      for name, role in aws_iam_role.deploy : name => jsondecode(role.assume_role_policy).Statement
      } == {
      for name, environment in { prod = "production", stage = "stage" } : name => [{
        Effect    = "Allow"
        Principal = { Federated = aws_iam_openid_connect_provider.github.arn }
        Action    = "sts:AssumeRoleWithWebIdentity"
        Condition = {
          StringEquals = {
            "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
            "token.actions.githubusercontent.com:sub" = "repo:example/${var.github_repository}:environment:${environment}"
          }
        }
      }]
    }
    error_message = "Each deploy role trusts the jobs of its own GitHub environment and no others."
  }
}

run "state_bucket_stays_private" {
  command = plan

  assert {
    condition = (
      aws_s3_bucket_public_access_block.state.block_public_acls &&
      aws_s3_bucket_public_access_block.state.block_public_policy &&
      aws_s3_bucket_public_access_block.state.ignore_public_acls &&
      aws_s3_bucket_public_access_block.state.restrict_public_buckets
    )
    error_message = "The state holds secrets, so its bucket refuses every form of public access."
  }
}

run "a_name_too_long_for_the_resources_is_refused" {
  command = plan

  variables {
    name = "a-name-of-twenty-seven-char"
  }

  expect_failures = [var.name]
}

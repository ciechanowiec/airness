# Proves what the environments rely on: nothing is served before the DNS records are in place, CloudFront leads to the
# application with the header the load balancer asks for, and the data stays private and is not deleted. The providers are
# mocked, so the test asks nothing of AWS, and a mocked resource gets a random text, so the ones AWS names by an ARN get
# a valid one.

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_lb" {
    defaults = { arn = "arn:aws:elasticloadbalancing:eu-central-1:123456789012:loadbalancer/app/mock/0123456789abcdef" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:eu-central-1:123456789012:targetgroup/mock/0123456789abcdef" }
  }
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:eu-central-1:123456789012:listener/app/mock/0123456789abcdef/0123456789abcdef" }
  }
  mock_resource "aws_acm_certificate" {
    defaults = { arn = "arn:aws:acm:eu-central-1:123456789012:certificate/mock" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/mock" }
  }
  mock_resource "aws_sesv2_email_identity" {
    defaults = { arn = "arn:aws:ses:eu-central-1:123456789012:identity/app.example.com" }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:eu-central-1:123456789012:mock" }
  }
  mock_resource "aws_cognito_user_pool" {
    defaults = { id = "eu-central-1_mock" }
  }
}

mock_provider "aws" {
  alias = "us_east_1"

  mock_resource "aws_acm_certificate" {
    defaults = { arn = "arn:aws:acm:us-east-1:123456789012:certificate/mock" }
  }
  mock_resource "aws_wafv2_web_acl" {
    defaults = { arn = "arn:aws:wafv2:us-east-1:123456789012:global/webacl/mock/mock" }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:us-east-1:123456789012:mock" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:123456789012:log-group:aws-waf-logs-mock" }
  }
}

mock_provider "random" {}

variables {
  name                    = "starter"
  environment             = "stage"
  region                  = "eu-central-1"
  domain                  = "app.example.com"
  alarm_email             = "operations@example.com"
  monthly_budget          = 100
  desired_count           = 1
  task_cpu                = 1024
  task_memory             = 2048
  database_instance_class = "db.t4g.micro"
  database_multi_az       = false
  image_digest            = "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
  dns_ready               = true
}

run "nothing_is_served_before_the_dns_records_are_in_place" {
  command = plan

  variables {
    dns_ready = false
  }

  assert {
    condition = (
      length(aws_ecs_service.app) == 0 && length(aws_lb_listener.https) == 0 &&
      length(aws_cloudfront_distribution.main) == 0 && !output.serving
    )
    error_message = "The first apply creates no service, listener or distribution."
  }
}

run "cloudfront_leads_to_the_application" {
  command = plan

  assert {
    condition = (
      aws_lb_listener.https[0].protocol == "HTTPS" &&
      aws_lb_listener.https[0].default_action[0].fixed_response[0].status_code == "403"
    )
    error_message = "The load balancer refuses a request that does not come from CloudFront."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.load_balancer_from_cloudfront.prefix_list_id ==
      data.aws_ec2_managed_prefix_list.cloudfront.id
    )
    error_message = "The rule of the load balancer admits the addresses of CloudFront."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.application_from_load_balancer.security_group_id ==
      aws_security_group.application.id &&
      aws_vpc_security_group_ingress_rule.application_from_load_balancer.referenced_security_group_id ==
      aws_security_group.load_balancer.id
    )
    error_message = "The rule of the application admits the load balancer."
  }

  assert {
    condition = (
      one(one(aws_lb_listener_rule.from_cloudfront[0].condition).http_header).http_header_name == "X-Origin-Verify" &&
      one(one(one(aws_lb_listener_rule.from_cloudfront[0].condition).http_header).values) == random_password.origin.result
    )
    error_message = "The load balancer forwards only what carries the secret header."
  }

  assert {
    condition = (
      one(one(aws_cloudfront_distribution.main[0].origin).custom_header).value == random_password.origin.result &&
      one(aws_cloudfront_distribution.main[0].aliases) == "app.example.com" && output.serving
    )
    error_message = "CloudFront serves the domain and adds the secret header."
  }
}

run "the_uploads_stay_private" {
  command = plan

  assert {
    condition = (
      aws_s3_bucket_public_access_block.uploads.block_public_acls &&
      aws_s3_bucket_public_access_block.uploads.block_public_policy &&
      aws_s3_bucket_public_access_block.uploads.ignore_public_acls &&
      aws_s3_bucket_public_access_block.uploads.restrict_public_buckets
    )
    error_message = "The bucket of the uploads refuses every form of public access."
  }
}

run "the_database_is_private_encrypted_and_kept" {
  command = plan

  assert {
    condition = (
      !aws_db_instance.main.publicly_accessible && aws_db_instance.main.storage_encrypted &&
      aws_db_instance.main.deletion_protection && !aws_db_instance.main.skip_final_snapshot &&
      aws_db_instance.main.backup_retention_period == 14
    )
    error_message = "The database has no public address, is encrypted, backed up for 14 days and protected from deletion."
  }
}

run "a_name_too_long_for_the_resources_is_refused" {
  command = plan

  variables {
    name = "a-name-of-twenty-seven-char"
  }

  expect_failures = [var.name]
}

run "an_environment_too_long_for_the_resources_is_refused" {
  command = plan

  variables {
    environment = "production"
  }

  expect_failures = [var.environment]
}

run "a_tag_in_place_of_an_image_digest_is_refused" {
  command = plan

  variables {
    image_digest = "latest"
  }

  expect_failures = [var.image_digest]
}

# Proves that OpenTofu keeps the key and the salt of imgproxy out of its output. The providers are mocked, so the test
# asks nothing of AWS.

mock_provider "aws" {}

mock_provider "aws" {
  alias = "us_east_1"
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
  dns_ready               = false
}

run "the_key_and_salt_of_imgproxy_are_never_printed" {
  command = plan

  plan_options {
    target = [random_bytes.images_key, random_bytes.images_salt]
  }

  assert {
    condition     = issensitive(random_bytes.images_key.hex) && issensitive(random_bytes.images_salt.hex)
    error_message = "OpenTofu must treat the key and the salt as sensitive."
  }
}

# The stage environment. Its state lives in the bucket the bootstrap root made, which init names:
#   tofu init -backend-config=bucket=<state bucket> -backend-config=region=<region>
language {
  compatible_with {
    opentofu = ">= 1.12.0"
  }
}

terraform {
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "6.75.0"
    }
    random = {
      source  = "hashicorp/random"
      version = "3.9.1"
    }
  }

  backend "s3" {
    key          = "stage/terraform.tfstate"
    encrypt      = true
    use_lockfile = true
  }
}

locals {
  name        = "starter"
  environment = "stage"
  tags = {
    Application = local.name
    Environment = local.environment
    ManagedBy   = "opentofu"
  }
}

provider "aws" {
  region = var.region

  default_tags {
    tags = local.tags
  }
}

# CloudFront reads its certificate and its web application firewall from this region alone.
provider "aws" {
  alias  = "us_east_1"
  region = "us-east-1"

  default_tags {
    tags = local.tags
  }
}

module "app" {
  source = "../../modules/app"

  providers = {
    aws           = aws
    aws.us_east_1 = aws.us_east_1
  }

  name                    = local.name
  environment             = local.environment
  region                  = var.region
  domain                  = "stage.app.example.com"
  alarm_email             = "operations@example.com"
  monthly_budget          = 100
  desired_count           = 1
  task_cpu                = 1024
  task_memory             = 2048
  database_instance_class = "db.t4g.micro"
  database_multi_az       = false
  image_digest            = var.image_digest
  # Set to true once the records the first apply prints are in place at the DNS host.
  dns_ready = false
}

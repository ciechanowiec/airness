# One role per environment, which the release workflow assumes from GitHub Actions, each only from a job of this
# repository that runs in the GitHub environment of the same name, so a stage job can never change production
# and the approvals production requires cannot be passed by. A role reaches only its own environment: every
# resource whose name or ARN can carry the environment's name prefix by that prefix, the resources AWS knows only
# by an identifier by their Environment tag, and the roles it creates are held within its environment's workload
# boundary, so no role it makes can do more than that environment's application. The release pushes the image
# once, from the stage job, and production runs the same digest, so only the stage role pushes.

resource "aws_iam_openid_connect_provider" "github" {
  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
}

locals {
  scope      = "${var.region}:${local.account_id}"
  repository = "repo:${var.github_owner}/${var.github_repository}"
  image_read = [
    "ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:DescribeImages", "ecr:DescribeRepositories",
    "ecr:GetDownloadUrlForLayer", "ecr:ListImages", "ecr:ListTagsForResource",
  ]
  image_push = ["ecr:CompleteLayerUpload", "ecr:InitiateLayerUpload", "ecr:PutImage", "ecr:UploadLayerPart"]

  # Each environment root, by the name its resources begin with after the application's, with the GitHub
  # environment its job runs in.
  # The resources AWS knows only by an identifier are reached by the Environment tag the environment roots give
  # every resource.
  environments = {
    stage = { github = "stage" }
    prod  = { github = "production" }
  }

  role_path = "arn:aws:iam::${local.account_id}:role/${var.name}"
}

# The most any role of an environment may do, whatever its own policy says.
resource "aws_iam_policy" "workload_boundary" {
  for_each    = local.environments
  name        = "${var.name}-${each.key}-workload-boundary"
  description = "The most the roles of the ${var.name} ${each.key} environment may do."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "RegistryLogin"
        Effect   = "Allow"
        Action   = "ecr:GetAuthorizationToken"
        Resource = "*"
      },
      {
        Sid      = "PullImage"
        Effect   = "Allow"
        Action   = ["ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:GetDownloadUrlForLayer"]
        Resource = aws_ecr_repository.app.arn
      },
      {
        Sid      = "WriteLogs"
        Effect   = "Allow"
        Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource = "arn:aws:logs:${local.scope}:log-group:/ecs/${var.name}-${each.key}:*"
      },
      {
        Sid      = "ReadSecrets"
        Effect   = "Allow"
        Action   = "secretsmanager:GetSecretValue"
        Resource = "arn:aws:secretsmanager:${local.scope}:secret:${var.name}-${each.key}-*"
      },
      {
        Sid      = "ListUploads"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = "arn:aws:s3:::${var.name}-${each.key}-uploads-${local.account_id}"
      },
      {
        Sid      = "ReadWriteUploads"
        Effect   = "Allow"
        Action   = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
        Resource = "arn:aws:s3:::${var.name}-${each.key}-uploads-${local.account_id}/*"
      },
      {
        Sid    = "SendEmail"
        Effect = "Allow"
        Action = "ses:SendEmail"
        Resource = [
          "arn:aws:ses:${local.scope}:identity/*",
          "arn:aws:ses:${local.scope}:configuration-set/${var.name}-${each.key}",
        ]
      },
    ]
  })
}

resource "aws_iam_role" "deploy" {
  for_each             = local.environments
  name                 = "${var.name}-deploy-${each.key}"
  description          = "Assumed by the ${each.value.github} jobs of ${var.github_owner}/${var.github_repository}."
  max_session_duration = 7200
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Federated = aws_iam_openid_connect_provider.github.arn }
      Action    = "sts:AssumeRoleWithWebIdentity"
      Condition = {
        StringEquals = {
          "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
          "token.actions.githubusercontent.com:sub" = "${local.repository}:environment:${each.value.github}"
        }
      }
    }]
  })
}

# The release builds and pushes the image once, in the stage job, and production runs the same digest.
resource "aws_iam_policy" "deploy_release_stage" {
  name        = "${var.name}-deploy-stage-release"
  description = "Pushes the image of ${var.name} and keeps the state of its stage environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "RegistryLogin"
        Effect   = "Allow"
        Action   = "ecr:GetAuthorizationToken"
        Resource = "*"
      },
      {
        Sid      = "Image"
        Effect   = "Allow"
        Action   = concat(local.image_read, local.image_push)
        Resource = aws_ecr_repository.app.arn
      },
      {
        Sid      = "ListState"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = aws_s3_bucket.state.arn
      },
      {
        Sid    = "ReadWriteState"
        Effect = "Allow"
        Action = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
        Resource = [
          "${aws_s3_bucket.state.arn}/stage/terraform.tfstate",
          "${aws_s3_bucket.state.arn}/stage/terraform.tfstate.tflock",
        ]
      },
    ]
  })
}

resource "aws_iam_policy" "deploy_release_prod" {
  name        = "${var.name}-deploy-prod-release"
  description = "Reads the image of ${var.name} and keeps the state of its prod environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "RegistryLogin"
        Effect   = "Allow"
        Action   = "ecr:GetAuthorizationToken"
        Resource = "*"
      },
      {
        Sid      = "Image"
        Effect   = "Allow"
        Action   = local.image_read
        Resource = aws_ecr_repository.app.arn
      },
      {
        Sid      = "ListState"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = aws_s3_bucket.state.arn
      },
      {
        Sid    = "ReadWriteState"
        Effect = "Allow"
        Action = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
        Resource = [
          "${aws_s3_bucket.state.arn}/prod/terraform.tfstate",
          "${aws_s3_bucket.state.arn}/prod/terraform.tfstate.tflock",
        ]
      },
    ]
  })
}

# Reading, and the few actions AWS can neither scope to a resource nor to a tag, in the environments' region and
# in us-east-1, where CloudFront, its certificate, its firewall and the global services answer. Deregistering a
# task definition is one of them, which leaves every running task as it is.
resource "aws_iam_policy" "deploy_read" {
  name        = "${var.name}-deploy-read"
  description = "Reads what the environments of ${var.name} refer to, in their regions."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid    = "Read"
      Effect = "Allow"
      Action = [
        "acm:ListCertificates", "cloudfront:GetResponseHeadersPolicy", "cloudfront:ListDistributions",
        "cloudfront:ListResponseHeadersPolicies", "cloudwatch:DescribeAlarms", "cognito-idp:DescribeUserPoolDomain",
        "cognito-idp:ListUserPools", "ec2:Describe*", "ecs:DeregisterTaskDefinition", "ecs:DescribeTaskDefinition",
        "ecs:ListClusters", "ecs:ListServices", "ecs:ListTaskDefinitions", "elasticloadbalancing:Describe*",
        "kms:ListAliases", "kms:ListKeys", "logs:CreateLogDelivery", "logs:DeleteLogDelivery",
        "logs:DescribeLogGroups", "logs:DescribeResourcePolicies", "logs:GetLogDelivery", "logs:ListLogDeliveries",
        "logs:PutResourcePolicy", "logs:UpdateLogDelivery", "rds:Describe*", "secretsmanager:ListSecrets",
        "ses:ListConfigurationSets", "ses:ListEmailIdentities", "sns:ListTopics", "wafv2:ListWebACLs",
      ]
      Resource  = "*"
      Condition = { StringEquals = { "aws:RequestedRegion" = [var.region, "us-east-1"] } }
    }]
  })
}

# No role of one environment touches what carries the Environment tag of another, whatever else allows it.
resource "aws_iam_policy" "deploy_fence" {
  for_each    = local.environments
  name        = "${var.name}-deploy-${each.key}-fence"
  description = "Keeps the ${each.key} deploy role of ${var.name} away from every other environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid      = "OtherEnvironments"
      Effect   = "Deny"
      Action   = ["acm:*", "cloudfront:*", "cognito-idp:*", "ec2:*", "kms:*", "ses:*"]
      Resource = "*"
      Condition = {
        Null            = { "aws:ResourceTag/Environment" = "false" }
        StringNotEquals = { "aws:ResourceTag/Environment" = each.key }
      }
    }]
  })
}

resource "aws_iam_policy" "deploy_network" {
  for_each    = local.environments
  name        = "${var.name}-deploy-${each.key}-network"
  description = "Manages the network and the load balancer of the ${var.name} ${each.key} environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "Network"
        Effect = "Allow"
        Action = [
          "ec2:AssociateRouteTable", "ec2:AttachInternetGateway", "ec2:AuthorizeSecurityGroupEgress",
          "ec2:AuthorizeSecurityGroupIngress", "ec2:CreateInternetGateway", "ec2:CreateRoute", "ec2:CreateRouteTable",
          "ec2:CreateSecurityGroup", "ec2:CreateSubnet", "ec2:CreateTags", "ec2:CreateVpc", "ec2:CreateVpcEndpoint",
          "ec2:DeleteInternetGateway", "ec2:DeleteRoute", "ec2:DeleteRouteTable", "ec2:DeleteSecurityGroup",
          "ec2:DeleteSubnet", "ec2:DeleteTags", "ec2:DeleteVpc", "ec2:DeleteVpcEndpoints",
          "ec2:DetachInternetGateway", "ec2:DisassociateRouteTable", "ec2:GetManagedPrefixListEntries",
          "ec2:ModifySecurityGroupRules", "ec2:ModifySubnetAttribute", "ec2:ModifyVpcAttribute",
          "ec2:ModifyVpcEndpoint", "ec2:ReplaceRoute", "ec2:RevokeSecurityGroupEgress",
          "ec2:RevokeSecurityGroupIngress", "ec2:UpdateSecurityGroupRuleDescriptionsEgress",
          "ec2:UpdateSecurityGroupRuleDescriptionsIngress",
        ]
        Resource = ["arn:aws:ec2:${local.scope}:*", "arn:aws:ec2:${var.region}:aws:prefix-list/*"]
      },
      {
        Sid    = "LoadBalancer"
        Effect = "Allow"
        Action = "elasticloadbalancing:*"
        Resource = [
          "arn:aws:elasticloadbalancing:${local.scope}:loadbalancer/app/${var.name}-${each.key}/*",
          "arn:aws:elasticloadbalancing:${local.scope}:targetgroup/${var.name}-${each.key}/*",
          "arn:aws:elasticloadbalancing:${local.scope}:listener/app/${var.name}-${each.key}/*",
          "arn:aws:elasticloadbalancing:${local.scope}:listener-rule/app/${var.name}-${each.key}/*",
        ]
      },
      {
        Sid      = "ServiceLinkedRoles"
        Effect   = "Allow"
        Action   = "iam:CreateServiceLinkedRole"
        Resource = "arn:aws:iam::${local.account_id}:role/aws-service-role/*"
        Condition = {
          StringEquals = {
            "iam:AWSServiceName" = ["ecs.amazonaws.com", "elasticloadbalancing.amazonaws.com", "rds.amazonaws.com"]
          }
        }
      },
    ]
  })
}

resource "aws_iam_policy" "deploy_compute" {
  for_each    = local.environments
  name        = "${var.name}-deploy-${each.key}-compute"
  description = "Manages the containers, roles, logs and alarms of the ${var.name} ${each.key} environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "Containers"
        Effect = "Allow"
        Action = "ecs:*"
        Resource = [
          "arn:aws:ecs:${local.scope}:*/${var.name}-${each.key}",
          "arn:aws:ecs:${local.scope}:*/${var.name}-${each.key}/*",
          "arn:aws:ecs:${local.scope}:*/${var.name}-${each.key}:*",
        ]
      },
      {
        Sid      = "CreateBoundedRoles"
        Effect   = "Allow"
        Action   = ["iam:CreateRole", "iam:DeleteRolePolicy", "iam:PutRolePermissionsBoundary", "iam:PutRolePolicy"]
        Resource = "${local.role_path}/${var.name}-${each.key}-*"
        Condition = {
          StringEquals = { "iam:PermissionsBoundary" = aws_iam_policy.workload_boundary[each.key].arn }
        }
      },
      {
        Sid    = "ManageRoles"
        Effect = "Allow"
        Action = [
          "iam:DeleteRole", "iam:GetRole", "iam:GetRolePolicy", "iam:ListAttachedRolePolicies",
          "iam:ListInstanceProfilesForRole", "iam:ListRolePolicies", "iam:TagRole", "iam:UntagRole",
          "iam:UpdateAssumeRolePolicy", "iam:UpdateRole", "iam:UpdateRoleDescription",
        ]
        Resource = "${local.role_path}/${var.name}-${each.key}-*"
      },
      {
        Sid       = "PassRoles"
        Effect    = "Allow"
        Action    = "iam:PassRole"
        Resource  = "${local.role_path}/${var.name}-${each.key}-*"
        Condition = { StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" } }
      },
      {
        Sid    = "LogGroups"
        Effect = "Allow"
        Action = [
          "logs:CreateLogGroup", "logs:DeleteLogGroup", "logs:DeleteRetentionPolicy", "logs:ListTagsForResource",
          "logs:ListTagsLogGroup", "logs:PutRetentionPolicy", "logs:TagLogGroup", "logs:TagResource",
          "logs:UntagLogGroup", "logs:UntagResource",
        ]
        Resource = [
          "arn:aws:logs:${local.scope}:log-group:/ecs/${var.name}-${each.key}",
          "arn:aws:logs:${local.scope}:log-group:/ecs/${var.name}-${each.key}:*",
          "arn:aws:logs:us-east-1:${local.account_id}:log-group:aws-waf-logs-${var.name}-${each.key}",
          "arn:aws:logs:us-east-1:${local.account_id}:log-group:aws-waf-logs-${var.name}-${each.key}:*",
        ]
      },
      {
        Sid    = "Alarms"
        Effect = "Allow"
        Action = [
          "cloudwatch:DeleteAlarms", "cloudwatch:DescribeAlarms", "cloudwatch:ListTagsForResource",
          "cloudwatch:PutMetricAlarm", "cloudwatch:TagResource", "cloudwatch:UntagResource",
        ]
        Resource = "arn:aws:cloudwatch:${local.scope}:alarm:${var.name}-${each.key}-*"
      },
      {
        Sid    = "AlarmTopic"
        Effect = "Allow"
        Action = [
          "sns:CreateTopic", "sns:DeleteTopic", "sns:GetSubscriptionAttributes", "sns:GetTopicAttributes",
          "sns:ListSubscriptionsByTopic", "sns:ListTagsForResource", "sns:SetSubscriptionAttributes",
          "sns:SetTopicAttributes", "sns:Subscribe", "sns:TagResource", "sns:Unsubscribe", "sns:UntagResource",
        ]
        Resource = "arn:aws:sns:${local.scope}:${var.name}-${each.key}-*"
      },
      {
        Sid      = "CreateKeys"
        Effect   = "Allow"
        Action   = ["kms:CreateKey", "kms:TagResource"]
        Resource = "*"
        Condition = {
          StringEquals = { "aws:RequestTag/Application" = var.name, "aws:RequestTag/Environment" = each.key }
        }
      },
      {
        Sid    = "ManageKeys"
        Effect = "Allow"
        Action = [
          "kms:DescribeKey", "kms:EnableKeyRotation", "kms:GetKeyPolicy", "kms:GetKeyRotationStatus",
          "kms:ListResourceTags", "kms:PutKeyPolicy", "kms:ScheduleKeyDeletion", "kms:TagResource",
          "kms:UntagResource", "kms:UpdateKeyDescription",
        ]
        Resource  = "arn:aws:kms:${local.scope}:key/*"
        Condition = { StringEquals = { "aws:ResourceTag/Environment" = each.key } }
      },
    ]
  })
}

resource "aws_iam_policy" "deploy_data" {
  for_each    = local.environments
  name        = "${var.name}-deploy-${each.key}-data"
  description = "Manages the database, secrets and uploads bucket of the ${var.name} ${each.key} environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "Database"
        Effect = "Allow"
        Action = "rds:*"
        Resource = [
          "arn:aws:rds:${local.scope}:db:${var.name}-${each.key}",
          "arn:aws:rds:${local.scope}:pg:${var.name}-${each.key}-*",
          "arn:aws:rds:${local.scope}:subgrp:${var.name}-${each.key}",
          "arn:aws:rds:${local.scope}:snapshot:${var.name}-${each.key}-*",
          "arn:aws:rds:${local.scope}:og:default:postgres-*",
        ]
      },
      {
        Sid    = "Secrets"
        Effect = "Allow"
        Action = [
          "secretsmanager:CreateSecret", "secretsmanager:DeleteSecret", "secretsmanager:DescribeSecret",
          "secretsmanager:GetResourcePolicy", "secretsmanager:GetSecretValue", "secretsmanager:PutSecretValue",
          "secretsmanager:RestoreSecret", "secretsmanager:TagResource", "secretsmanager:UntagResource",
          "secretsmanager:UpdateSecret",
        ]
        Resource = "arn:aws:secretsmanager:${local.scope}:secret:${var.name}-${each.key}-*"
      },
      {
        Sid    = "UploadsBucket"
        Effect = "Allow"
        Action = [
          "s3:CreateBucket", "s3:DeleteBucket", "s3:DeleteBucketPolicy", "s3:Get*", "s3:ListBucket", "s3:Put*",
        ]
        Resource = "arn:aws:s3:::${var.name}-${each.key}-uploads-${local.account_id}"
      },
    ]
  })
}

resource "aws_iam_policy" "deploy_edge" {
  for_each    = local.environments
  name        = "${var.name}-deploy-${each.key}-edge"
  description = "Manages the certificates, distribution and firewall of the ${var.name} ${each.key} environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid       = "RequestCertificates"
        Effect    = "Allow"
        Action    = ["acm:AddTagsToCertificate", "acm:RequestCertificate"]
        Resource  = "*"
        Condition = { StringEquals = { "aws:RequestTag/Environment" = each.key } }
      },
      {
        Sid    = "Certificates"
        Effect = "Allow"
        Action = [
          "acm:AddTagsToCertificate", "acm:DeleteCertificate", "acm:DescribeCertificate", "acm:GetCertificate",
          "acm:ListTagsForCertificate", "acm:RemoveTagsFromCertificate", "acm:UpdateCertificateOptions",
        ]
        Resource = [
          "arn:aws:acm:${local.scope}:certificate/*",
          "arn:aws:acm:us-east-1:${local.account_id}:certificate/*",
        ]
        Condition = { StringEquals = { "aws:ResourceTag/Environment" = each.key } }
      },
      {
        Sid       = "CreateDistribution"
        Effect    = "Allow"
        Action    = ["cloudfront:CreateDistribution", "cloudfront:TagResource"]
        Resource  = "*"
        Condition = { StringEquals = { "aws:RequestTag/Environment" = each.key } }
      },
      {
        Sid    = "Distribution"
        Effect = "Allow"
        Action = [
          "cloudfront:DeleteDistribution", "cloudfront:GetDistribution", "cloudfront:GetDistributionConfig",
          "cloudfront:ListTagsForResource", "cloudfront:TagResource", "cloudfront:UntagResource",
          "cloudfront:UpdateDistribution",
        ]
        Resource  = "arn:aws:cloudfront::${local.account_id}:distribution/*"
        Condition = { StringEquals = { "aws:ResourceTag/Environment" = each.key } }
      },
      {
        Sid    = "Firewall"
        Effect = "Allow"
        Action = [
          "wafv2:CreateWebACL", "wafv2:DeleteLoggingConfiguration", "wafv2:DeleteWebACL",
          "wafv2:GetLoggingConfiguration", "wafv2:GetWebACL", "wafv2:ListTagsForResource",
          "wafv2:PutLoggingConfiguration", "wafv2:TagResource", "wafv2:UntagResource", "wafv2:UpdateWebACL",
        ]
        Resource = [
          "arn:aws:wafv2:us-east-1:${local.account_id}:global/webacl/${var.name}-${each.key}/*",
          "arn:aws:wafv2:us-east-1:*:global/managedruleset/*/*",
        ]
      },
    ]
  })
}

resource "aws_iam_policy" "deploy_identity" {
  for_each    = local.environments
  name        = "${var.name}-deploy-${each.key}-identity"
  description = "Manages the sign-in, email and budget of the ${var.name} ${each.key} environment."
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid       = "CreateUserPool"
        Effect    = "Allow"
        Action    = "cognito-idp:CreateUserPool"
        Resource  = "*"
        Condition = { StringEquals = { "aws:RequestTag/Environment" = each.key } }
      },
      {
        Sid    = "UserPool"
        Effect = "Allow"
        Action = [
          "cognito-idp:CreateGroup", "cognito-idp:CreateUserPoolClient", "cognito-idp:CreateUserPoolDomain",
          "cognito-idp:DeleteGroup", "cognito-idp:DeleteUserPool", "cognito-idp:DeleteUserPoolClient",
          "cognito-idp:DeleteUserPoolDomain", "cognito-idp:DescribeUserPool", "cognito-idp:DescribeUserPoolClient",
          "cognito-idp:GetGroup", "cognito-idp:GetUserPoolMfaConfig", "cognito-idp:ListTagsForResource",
          "cognito-idp:ListUserPoolClients", "cognito-idp:SetUserPoolMfaConfig", "cognito-idp:TagResource",
          "cognito-idp:UntagResource", "cognito-idp:UpdateGroup", "cognito-idp:UpdateUserPool",
          "cognito-idp:UpdateUserPoolClient", "cognito-idp:UpdateUserPoolDomain",
        ]
        Resource  = "arn:aws:cognito-idp:${local.scope}:userpool/*"
        Condition = { StringEquals = { "aws:ResourceTag/Environment" = each.key } }
      },
      {
        Sid    = "Email"
        Effect = "Allow"
        Action = [
          "ses:CreateConfigurationSet", "ses:CreateEmailIdentity", "ses:CreateEmailIdentityPolicy",
          "ses:DeleteConfigurationSet", "ses:DeleteEmailIdentity", "ses:DeleteEmailIdentityPolicy",
          "ses:GetConfigurationSet", "ses:GetEmailIdentity", "ses:GetEmailIdentityPolicies",
          "ses:ListTagsForResource", "ses:PutConfigurationSetDeliveryOptions",
          "ses:PutConfigurationSetReputationOptions", "ses:PutConfigurationSetSendingOptions",
          "ses:PutConfigurationSetSuppressionOptions", "ses:PutConfigurationSetTrackingOptions",
          "ses:PutConfigurationSetVdmOptions", "ses:PutEmailIdentityConfigurationSetAttributes",
          "ses:PutEmailIdentityDkimSigningAttributes", "ses:PutEmailIdentityMailFromAttributes", "ses:TagResource",
          "ses:UntagResource", "ses:UpdateEmailIdentityPolicy",
        ]
        Resource = [
          "arn:aws:ses:${local.scope}:identity/*",
          "arn:aws:ses:${local.scope}:configuration-set/${var.name}-${each.key}",
        ]
      },
      {
        Sid    = "Budget"
        Effect = "Allow"
        Action = [
          "budgets:ListTagsForResource", "budgets:ModifyBudget", "budgets:TagResource", "budgets:UntagResource",
          "budgets:ViewBudget",
        ]
        Resource = "arn:aws:budgets::${local.account_id}:budget/${var.name}-${each.key}"
      },
    ]
  })
}

locals {
  deploy_attachments = merge([
    for environment in keys(local.environments) : {
      for part, policy in {
        read     = aws_iam_policy.deploy_read.arn
        fence    = aws_iam_policy.deploy_fence[environment].arn
        network  = aws_iam_policy.deploy_network[environment].arn
        compute  = aws_iam_policy.deploy_compute[environment].arn
        data     = aws_iam_policy.deploy_data[environment].arn
        edge     = aws_iam_policy.deploy_edge[environment].arn
        identity = aws_iam_policy.deploy_identity[environment].arn
      } : "${environment}-${part}" => { role = aws_iam_role.deploy[environment].name, policy = policy }
    }
  ]...)
}

resource "aws_iam_role_policy_attachment" "deploy_release" {
  for_each = {
    stage = aws_iam_policy.deploy_release_stage.arn
    prod  = aws_iam_policy.deploy_release_prod.arn
  }
  role       = aws_iam_role.deploy[each.key].name
  policy_arn = each.value
}

resource "aws_iam_role_policy_attachment" "deploy" {
  for_each   = local.deploy_attachments
  role       = each.value.role
  policy_arn = each.value.policy
}

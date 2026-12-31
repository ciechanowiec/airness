# The application runs on Fargate, reads its secrets from Secrets Manager when a task starts, and signs its AWS
# requests with the task role.

resource "aws_ecs_cluster" "main" {
  name = local.prefix

  setting {
    name  = "containerInsights"
    value = "enabled"
  }

  configuration {
    execute_command_configuration {
      logging = "DEFAULT"
    }
  }
}

resource "aws_cloudwatch_log_group" "app" {
  name              = "/ecs/${local.prefix}"
  retention_in_days = 90
}

resource "random_password" "database" {
  length  = 40
  special = false
}

# Signs Payload's own values and seals the cookie a sign-in attempt carries.
resource "random_password" "signing" {
  length  = 64
  special = false
}

resource "aws_secretsmanager_secret" "app" {
  name                    = "${local.prefix}-app"
  description             = "The secrets the application of ${local.prefix} reads when it starts."
  recovery_window_in_days = 7
}

# node-postgres reads the certificate authorities of Amazon RDS from the file the URL names, and checks the
# certificate of the database and its host name against them.
resource "aws_secretsmanager_secret_version" "app" {
  secret_id = aws_secretsmanager_secret.app.id
  secret_string = jsonencode({
    database_url = format(
      "postgres://%s:%s@%s/%s?sslmode=verify-full&sslrootcert=%s",
      local.database_user, random_password.database.result, aws_db_instance.main.endpoint, local.database_name,
      local.database_ca,
    )
    payload_secret     = random_password.signing.result
    oidc_client_secret = aws_cognito_user_pool_client.app.client_secret
  })
}

locals {
  task_trust = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Action    = "sts:AssumeRole"
      Condition = {
        StringEquals = { "aws:SourceAccount" = local.account_id }
        ArnLike      = { "aws:SourceArn" = "arn:aws:ecs:${var.region}:${local.account_id}:*" }
      }
    }]
  })
}

# What ECS itself needs to start a task: the image, the log stream and the secrets.
resource "aws_iam_role" "execution" {
  name                 = "${local.prefix}-execution"
  path                 = local.role_path
  permissions_boundary = local.boundary_arn
  assume_role_policy   = local.task_trust
}

resource "aws_iam_role_policy" "execution" {
  name = "start-task"
  role = aws_iam_role.execution.id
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
        Resource = data.aws_ecr_repository.app.arn
      },
      {
        Sid      = "WriteLogs"
        Effect   = "Allow"
        Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource = "${aws_cloudwatch_log_group.app.arn}:*"
      },
      {
        Sid      = "ReadSecrets"
        Effect   = "Allow"
        Action   = "secretsmanager:GetSecretValue"
        Resource = aws_secretsmanager_secret.app.arn
      },
    ]
  })
}

# What the running application needs: the uploads bucket, and sending email from its own domain.
resource "aws_iam_role" "task" {
  name                 = "${local.prefix}-task"
  path                 = local.role_path
  permissions_boundary = local.boundary_arn
  assume_role_policy   = local.task_trust
}

resource "aws_iam_role_policy" "task" {
  name = "run-application"
  role = aws_iam_role.task.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "ListUploads"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = aws_s3_bucket.uploads.arn
      },
      {
        Sid      = "ReadWriteUploads"
        Effect   = "Allow"
        Action   = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
        Resource = "${aws_s3_bucket.uploads.arn}/*"
      },
      {
        Sid      = "SendEmail"
        Effect   = "Allow"
        Action   = "ses:SendEmail"
        Resource = [aws_sesv2_email_identity.main.arn, aws_sesv2_configuration_set.main.arn]
      },
    ]
  })
}

locals {
  app_environment = {
    NEXT_PUBLIC_SERVER_URL = local.origin
    S3_BUCKET              = aws_s3_bucket.uploads.bucket
    S3_REGION              = var.region
    OIDC_ISSUER            = local.oidc_issuer
    OIDC_CLIENT_ID         = aws_cognito_user_pool_client.app.id
    OIDC_ROLES_CLAIM       = "cognito:groups"
    OIDC_LOGOUT_URL        = local.oidc_logout_url
    MAIL_FROM              = local.mail_from
    AWS_REGION             = var.region
  }

  app_secrets = {
    DATABASE_URL       = "database_url"
    PAYLOAD_SECRET     = "payload_secret"
    OIDC_CLIENT_SECRET = "oidc_client_secret"
  }
}

# The root filesystem stays writable: Next.js keeps its cache under .next/cache beside the server, and a Fargate
# volume mounted there would belong to root and stay closed to the unprivileged user the image runs as.
resource "aws_ecs_task_definition" "app" {
  family                   = local.prefix
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = var.task_cpu
  memory                   = var.task_memory
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task.arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "X86_64"
  }

  container_definitions = jsonencode([
    {
      name                   = "app"
      image                  = "${data.aws_ecr_repository.app.repository_url}@${var.image_digest}"
      essential              = true
      user                   = "10001:10001"
      privileged             = false
      readonlyRootFilesystem = false
      portMappings           = [{ containerPort = local.container_port, protocol = "tcp" }]
      environment            = [for name, value in local.app_environment : { name = name, value = value }]
      secrets = [
        for name, key in local.app_secrets :
        { name = name, valueFrom = "${aws_secretsmanager_secret.app.arn}:${key}::" }
      ]
      healthCheck = {
        command = [
          "CMD", "/nodejs/bin/node", "--eval",
          "fetch('http://127.0.0.1:${local.container_port}${local.health_path}').then((answer) => process.exit(answer.ok ? 0 : 1))"
        ]
        interval    = 30
        timeout     = 5
        retries     = 3
        startPeriod = 60
      }
      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.app.name
          "awslogs-region"        = var.region
          "awslogs-stream-prefix" = "app"
        }
      }
    },
  ])
}

resource "aws_ecs_service" "app" {
  count                              = var.dns_ready ? 1 : 0
  name                               = local.prefix
  cluster                            = aws_ecs_cluster.main.id
  task_definition                    = aws_ecs_task_definition.app.arn
  desired_count                      = var.desired_count
  launch_type                        = "FARGATE"
  platform_version                   = "LATEST"
  health_check_grace_period_seconds  = 120
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200
  propagate_tags                     = "SERVICE"
  enable_ecs_managed_tags            = true
  wait_for_steady_state              = true

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  network_configuration {
    subnets          = aws_subnet.public[*].id
    security_groups  = [aws_security_group.application.id]
    assign_public_ip = true
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.app.arn
    container_name   = "app"
    container_port   = local.container_port
  }

  depends_on = [aws_lb_listener_rule.from_cloudfront]
}

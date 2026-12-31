# The application runs on Fargate beside imgproxy, which renders its pictures from the uploads bucket. Both read
# their secrets from Secrets Manager when a task starts, and sign their AWS requests with the task role.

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

# imgproxy answers only addresses signed with this key and salt, which the application shares.
# OpenTofu prints the id of every resource, and the id of a random_id is its value, so a secret is never one.
resource "random_bytes" "images_key" {
  length = 32
}

resource "random_bytes" "images_salt" {
  length = 32
}

resource "aws_secretsmanager_secret" "app" {
  name                    = "${local.prefix}-app"
  description             = "The secrets the containers of ${local.prefix} read when they start."
  recovery_window_in_days = 7
}

resource "aws_secretsmanager_secret_version" "app" {
  secret_id = aws_secretsmanager_secret.app.id
  secret_string = jsonencode({
    APP_DATABASE_PASSWORD = random_password.database.result
    OIDC_CLIENT_SECRET    = aws_cognito_user_pool_client.app.client_secret
    APP_IMAGES_KEY        = random_bytes.images_key.hex
    APP_IMAGES_SALT       = random_bytes.images_salt.hex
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

# What the running containers need: the uploads bucket, and sending email from the application's own domain.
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
  # The imgproxy that compose.yaml runs, pinned to its digest.
  images_image = "darthsim/imgproxy:v4.0.28@sha256:ad2742dd009b8b19d4056b0caa2299ca1f89151edb3a6a8060e2e59555470cae"
  images_port  = 8081
  secret_arn   = aws_secretsmanager_secret.app.arn
  log_options = {
    "awslogs-group"  = aws_cloudwatch_log_group.app.name
    "awslogs-region" = var.region
  }

  app_environment = {
    APP_DATABASE_URL = format(
      "jdbc:postgresql://%s/%s?sslmode=verify-full&sslrootcert=%s",
      aws_db_instance.main.endpoint, local.database_name, local.database_ca,
    )
    APP_DATABASE_USERNAME = local.database_user
    APP_STORAGE_BUCKET    = aws_s3_bucket.uploads.bucket
    APP_STORAGE_REGION    = var.region
    APP_IMAGES_URL        = "http://127.0.0.1:${local.images_port}"
    OIDC_ISSUER           = local.oidc_issuer
    OIDC_CLIENT_ID        = aws_cognito_user_pool_client.app.id
    OIDC_ROLES_CLAIM      = "cognito:groups"
    OIDC_LOGOUT_URL       = local.oidc_logout_url
    MAIL_FROM             = local.mail_from
    AWS_REGION            = var.region
    # imgproxy shares the memory of the task.
    JAVA_TOOL_OPTIONS = "-XX:MaxRAMPercentage=60"
  }

  # Each is the key of the secret that holds its value.
  app_secrets = ["APP_DATABASE_PASSWORD", "OIDC_CLIENT_SECRET", "APP_IMAGES_KEY", "APP_IMAGES_SALT"]

  images_environment = {
    IMGPROXY_BIND                 = ":${local.images_port}"
    IMGPROXY_USE_S3               = "true"
    IMGPROXY_S3_REGION            = var.region
    IMGPROXY_S3_ALLOWED_BUCKETS   = aws_s3_bucket.uploads.bucket
    IMGPROXY_ALLOWED_SOURCES      = "s3://"
    IMGPROXY_KEEP_COPYRIGHT       = "false"
    IMGPROXY_MAX_SRC_FILE_SIZE    = "26214400"
    IMGPROXY_ENABLE_DEBUG_HEADERS = "true"
    AWS_REGION                    = var.region
  }

  images_secrets = {
    IMGPROXY_KEY  = "APP_IMAGES_KEY"
    IMGPROXY_SALT = "APP_IMAGES_SALT"
  }
}

# Neither container has a read-only root filesystem: the application writes Tomcat's work files, uploads in
# transit and the PDF font cache under /tmp, and libvips spills large pictures to disk there. A Fargate volume
# mounted at /tmp would belong to root and stay closed to the unprivileged user both images run as.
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
        for name in local.app_secrets : { name = name, valueFrom = "${local.secret_arn}:${name}::" }
      ]
      dependsOn = [{ containerName = "images", condition = "HEALTHY" }]
      healthCheck = {
        command = [
          "CMD", "wget", "--quiet", "--spider", "http://127.0.0.1:${local.container_port}/actuator/health/liveness"
        ]
        interval    = 30
        timeout     = 5
        retries     = 3
        startPeriod = 120
      }
      logConfiguration = {
        logDriver = "awslogs"
        options   = merge(local.log_options, { "awslogs-stream-prefix" = "app" })
      }
    },
    {
      name                   = "images"
      image                  = local.images_image
      essential              = true
      privileged             = false
      readonlyRootFilesystem = false
      environment            = [for name, value in local.images_environment : { name = name, value = value }]
      secrets = [
        for name, key in local.images_secrets : { name = name, valueFrom = "${local.secret_arn}:${key}::" }
      ]
      healthCheck = {
        command     = ["CMD", "imgproxy", "health"]
        interval    = 15
        timeout     = 5
        retries     = 3
        startPeriod = 10
      }
      logConfiguration = {
        logDriver = "awslogs"
        options   = merge(local.log_options, { "awslogs-stream-prefix" = "images" })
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
  health_check_grace_period_seconds  = 180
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

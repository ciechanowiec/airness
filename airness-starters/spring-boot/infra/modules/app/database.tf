# PostgreSQL of the major version compose.yaml runs, in the private subnets, encrypted, refusing every connection
# that is not TLS, and restorable to any second of the last 14 days.

resource "aws_db_subnet_group" "main" {
  name       = local.prefix
  subnet_ids = aws_subnet.private[*].id
}

resource "aws_db_parameter_group" "main" {
  name   = "${local.prefix}-postgres18"
  family = "postgres18"

  parameter {
    name  = "rds.force_ssl"
    value = "1"
  }

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_db_instance" "main" {
  identifier                          = local.prefix
  engine                              = "postgres"
  engine_version                      = "18"
  instance_class                      = var.database_instance_class
  multi_az                            = var.database_multi_az
  allocated_storage                   = 20
  max_allocated_storage               = 100
  storage_type                        = "gp3"
  storage_encrypted                   = true
  db_name                             = local.database_name
  username                            = local.database_user
  password                            = random_password.database.result
  db_subnet_group_name                = aws_db_subnet_group.main.name
  vpc_security_group_ids              = [aws_security_group.database.id]
  parameter_group_name                = aws_db_parameter_group.main.name
  publicly_accessible                 = false
  iam_database_authentication_enabled = true
  ca_cert_identifier                  = "rds-ca-rsa2048-g1"
  performance_insights_enabled        = true
  copy_tags_to_snapshot               = true
  deletion_protection                 = true
  backup_retention_period             = 14
  auto_minor_version_upgrade          = true
  skip_final_snapshot                 = false
  final_snapshot_identifier           = "${local.prefix}-final"
}

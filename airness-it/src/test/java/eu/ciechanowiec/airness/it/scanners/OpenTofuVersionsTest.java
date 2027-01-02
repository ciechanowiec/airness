package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The versions of AWS services are read from the configuration OpenTofu prints, through the variables of a called
// module, and held to the support AWS gives them and to the container the repository runs. The passing verdict over the
// same resources is the one each starter gets, whose lock file this configuration borrows.
@Tag("scanners")
@ResourceLock("scanners")
class OpenTofuVersionsTest {

    private static final String LOCK = ".terraform.lock.hcl";

    private static final String LIVE = """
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
        }

        variable "kubernetes" {
          type = string
        }

        variable "minor" {
          type    = string
          default = "30"
        }

        module "database" {
          source         = "../database"
          engine_version = "17.4"
        }

        resource "random_id" "value" {
          byte_length = 8
        }

        resource "aws_eks_cluster" "old" {
          name     = "old"
          role_arn = "arn:aws:iam::123456789012:role/eks"
          version  = "1.30"

          vpc_config {
            subnet_ids = ["subnet-1", "subnet-2"]
          }
        }

        resource "aws_eks_cluster" "composed" {
          name     = "composed"
          role_arn = "arn:aws:iam::123456789012:role/eks"
          version  = "1.${var.minor}"

          vpc_config {
            subnet_ids = ["subnet-1", "subnet-2"]
          }
        }

        resource "aws_eks_cluster" "late" {
          name     = "late"
          role_arn = "arn:aws:iam::123456789012:role/eks"
          version  = var.kubernetes

          vpc_config {
            subnet_ids = ["subnet-1", "subnet-2"]
          }
        }
        """;

    private static final String DATABASE = """
        variable "engine_version" {
          type = string
        }

        resource "aws_db_instance" "main" {
          engine              = "postgres"
          engine_version      = var.engine_version
          instance_class      = "db.t4g.micro"
          skip_final_snapshot = true
        }
        """;

    private static final String COMPOSE = """
        services:
          db:
            image: postgres:18-alpine
        """;

    // A whole plan whose AWS provider knows every value at once.
    private static final String MOCKED = """
        mock_provider "aws" {}

        run "plans" {
          command = plan
        }
        """;

    @Test
    void aPlanWithAMockedAwsProviderIsNoPlanOfTheRoot() {
        assertTrue(
            Run.OUTDATED.matches(
                "infra/live: no test plans this root module whole.*Plan it with the real AWS provider"
            ),
            Run.OUTDATED::toString
        );
    }

    @Test
    void theConfigurationFails() {
        assertEquals(1, Run.OUTDATED.status(), Run.OUTDATED::toString);
    }

    @Test
    void aVersionWithoutSupportNamesWhatToMoveTo() {
        assertTrue(
            Run.OUTDATED.matches(
                "infra/live: aws_eks_cluster.old: Amazon EKS 1.30: standard support ended on .*; move to 1[.]"
            ),
            Run.OUTDATED::toString
        );
    }

    @Test
    void theDatabaseIsComparedWithTheContainer() {
        assertTrue(
            Run.OUTDATED.matches(
                "PostgreSQL differs: 18-alpine in compose.yaml:3 .service db., 17.4 in infra/live: module.database"
            ),
            Run.OUTDATED::toString
        );
    }

    @Test
    void theMinorVersionIsLeftToAws() {
        assertTrue(
            Run.OUTDATED.matches("module.database.aws_db_instance.main: 17.4; name 17"), Run.OUTDATED::toString
        );
    }

    @Test
    void aVersionOnlyADeploymentKnowsIsListedAndPasses() {
        assertTrue(Run.OUTDATED.matches("infra/live: aws_eks_cluster.late: version"), Run.OUTDATED::toString);
        assertTrue(Run.OUTDATED.matches("infra/live: aws_eks_cluster.composed: version"), Run.OUTDATED::toString);
        assertFalse(Run.OUTDATED.matches("aws_eks_cluster.(late|composed): Amazon EKS"), Run.OUTDATED::toString);
    }

    /**
     * The one build every test reads.
     */
    private static final class Run {

        private static final Execution OUTDATED = Consumer.copy("opentofu-versions")
            .copyFrom(
                Harness.repository().resolve("airness-starters/spring-boot/infra/environments/prod").resolve(LOCK),
                "infra/live/" + LOCK
            ).write("infra/live/main.tf", LIVE).write("infra/database/main.tf", DATABASE).write("compose.yaml", COMPOSE)
            .write("infra/live/live.tftest.hcl", MOCKED)
            .maven("opentofu_versions", "airness:opentofu");
    }
}

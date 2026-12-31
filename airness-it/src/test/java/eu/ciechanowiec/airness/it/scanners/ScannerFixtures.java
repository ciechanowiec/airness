package eu.ciechanowiec.airness.it.scanners;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The scanner consumer, whose shell scripts, container definition and infrastructure inputs one case after another
 * rewrites, and every build of it, run once and in that order, so each build sees what the cases before it left.
 */
@UtilityClass
final class ScannerFixtures {

    private static final String SHELLCHECK = "airness:shellcheck";
    private static final String CHECKOV = "airness:checkov";
    private static final String OPENTOFU = "airness:opentofu";
    private static final String AZURE = "airness:azure-pipelines";
    private static final String REPORT_ONLY = "-Dairness.enforce=false";
    private static final String SCRIPT = "run.sh";
    private static final String DOCKERFILE = "Dockerfile";
    private static final String INFRA = "infra";
    private static final String TERRAFORM_MAIN = "infra/terraform/main.tf";
    private static final String TOFU_MAIN = "infra/live/main.tf";
    private static final String TOFU_TEST = "infra/live/live.tftest.hcl";
    private static final String TOFU_VALUES = "infra/live/terraform.tfvars";
    private static final String TERRAFORM_SOURCE = "\"hashicorp/random\"";
    private static final String REGISTRY_SOURCE = "\"registry.terraform.io/hashicorp/random\"";

    private static final String READY = """
        #!/bin/sh
        printf "%s\\n" ready
        """;

    private static final String UNSAFE = """
        #!/bin/sh
        value="hello world"
        echo $value
        """;

    private static final String HINT = """
        # shellcheck source=/dev/null
        . run.sh
        """;

    private static final String CLI_CONTAINER = """
        FROM alpine:3.22
        USER 65532
        WORKDIR /application
        """;

    private static final String ROOT_CONTAINER = """
        FROM alpine:3.22
        USER root
        WORKDIR /application
        """;

    private static final String SETTINGS = """
        type: recipe
        ---
        type: another-recipe
        """;

    private static final String CONFIG_MAP = """
        apiVersion: v1
        kind: ConfigMap
        metadata:
          name: settings
          namespace: scanner
        data:
          image: ordinary-configuration-data
        """;

    private static final String CHART = """
        apiVersion: v2
        name: scanner
        version: 0.1.0
        """;

    private static final String KUSTOMIZATION = """
        resources:
          - configmap.yaml
        """;

    private static final String RANDOM_ID = """
        resource "random_id" "value" {
          byte_length = 8
        }
        """;

    private static final String ZONES_OPEN = """
        data "aws_availability_zones" "selected" {
          state = "available"
          filter {
            name   = "opt-in-status"
            values = ["opt-in-not-required"]
          }
        }
        """;

    private static final String ZONES_PINNED = """
        data "aws_availability_zones" "selected" {
          state = "available"
          filter {
            name   = "zone-id"
            values = ["euc1-az1", "euc1-az2"]
          }
        }
        """;

    private static final String UNSAFE_BUCKET = """
        resource "aws_s3_bucket" "unsafe" {
          bucket = "airness-scanner-fixture"
        }
        """;

    private static final String BROKEN_BUCKET = """
        resource "aws_s3_bucket" "broken" {
        """;

    private static final String TERRAFORM_DATA = """
        resource "terraform_data" "value" {
          input = "ready"
        }
        """;

    private static final String SIZE = """
        variable "size" {
          type = number
        }

        output "double" {
          value = var.size * 2
        }
        """;

    private static final String CALLER = """
        language {
          compatible_with {
            opentofu = ">= 1.12.0"
          }
        }

        module "size" {
          source = "../size"
          size   = 2
        }

        output "double" {
          value = module.size.double
        }
        """;

    private static final String IGNORED_RANGE = """
        terraform {
          required_version = ">= 1.12.0"
        }

        """;

    private static final String TEST = """
        run "doubles" {
          command = plan
          variables { size = 2 }
          assert {
            condition     = output.double == 4
            error_message = "not doubled"
          }
        }
        """;

    private static final String WHOLE_TEST = """
        run "plans_whole" {
          command = plan
        }
        """;

    private static final String MOCKED_TEST = """
        mock_provider "random" {}

        """ + WHOLE_TEST;

    private static final String CONDITIONED = """
        variable "size" {
          type = number

          validation {
            condition     = var.size < 9
            error_message = "Too large."
          }
        }

        resource "terraform_data" "value" {
          input = var.size
        }
        """;

    // Passes in OpenTofu, although it plans other values than the committed ones and checks nothing.
    private static final String IDLE_TEST = """
        run "idle" {
          command = plan
          variables {
            size = 2
          }
        }
        """;

    private static final String REFUSING_TEST = WHOLE_TEST + """

        run "refuses_a_large_size" {
          command = plan
          variables {
            size = 9
          }
          expect_failures = [var.size]
        }
        """;

    private static final String PIPELINE = """
        trigger:
          - main
        pool:
          vmImage: ubuntu-26.04
        steps:
          - checkout: self
          - task: Vendor.Tool@3
            inputs:
              anything: goes
          - ${{ if eq(variables['Build.Reason'], 'PullRequest') }}:
              - template: ci/steps.yml
                parameters:
                  target: verify
          - bash: |
              set -eu
              cd "$(Build.SourcesDirectory)"
              printf '%s\\n' "$(Build.Reason)"
            condition: and(succeeded(), ne(variables['Build.Reason'], 'Schedule'))
        """;

    private static final String STEPS = """
        parameters:
          - name: target
            type: string
        steps:
          - script: make ${{ parameters.target }}
            env: ${{ parameters.env }}
        """;

    private static final String BROKEN_STEPS = """
        parameters:
          - name: target
            type: string
        steps:
          - script: |
              value="hello world"
              echo $value
            displayNam: Greet
          - template: gone.yml
          - script: make report
            condition: eq(variables['Build.Reason'], 'Schedule')
        """;

    private static final String UNFORMATTED = """
        resource "terraform_data" "value" {
          input   = "ready"
        }
        """;

    private static final String UNDECLARED = """
        resource "terraform_data" "value" {
          input = var.missing
        }
        """;

    private static final String OTHER_TOFU = """
        resource "terraform_data" "other" {}
        """;

    private static final String PROVIDER = """
        terraform {
          required_providers {
            random = {
              source  = "hashicorp/random"
              version = "3.9.1"
            }
          }
        }

        resource "random_id" "value" {
          byte_length = 8
        }
        """;

    private static final String TARGETED_TEST = """
        mock_provider "random" {}

        run "targeted" {
          command = plan
          plan_options {
            target = [random_id.value]
          }
          assert {
            condition     = random_id.value.byte_length == 8
            error_message = "not eight bytes"
          }
        }
        """;

    private static final String SOFT_FAIL = """
        soft-fail: true
        """;

    /**
     * A build of the scanner consumer, every build of it run on first use.
     *
     * @param id the build's execution id
     * @return the finished build
     * @throws IllegalArgumentException when no build of the scanner consumer has the id
     */
    static Execution execution(String id) {
        return Optional.ofNullable(Run.BY_ID.get(id))
            .orElseThrow(() -> new IllegalArgumentException("the scanner consumer has no build " + id));
    }

    private static final class Run {

        // Only the holder names the lock file, so its text is compiled into one class file alone.
        private static final String LOCK = """
            # This file is maintained automatically by "tofu init".
            # Manual edits may be lost in future updates.

            provider "registry.opentofu.org/hashicorp/random" {
              version     = "3.9.1"
              constraints = "3.9.1"
              hashes = [
                "h1:38E2VQmQDhws/3AL3D/EzBGuCseepyZRIswAOx8CqoQ=",
                "h1:7+qv9kpOpBC9EUPCubnPxh603tu3l9EIMMBkpbt1H1Y=",
                "h1:CEQeHfnUDB3uqAkKoEWfWgbj+kpoQHgcuPbAjPzbh+U=",
                "h1:HPYO9tf8KUSHqSdz1uOL97MLeaVHPaWPY1JW6tKU19E=",
                "h1:KYXiC06Pr3WJcIUbDq9MgdAbInO5zcRyHFqV1x5UcJg=",
                "h1:MygjbYH8CrPv8RUe75tZAFmrFNIzQLT45fiyYx7u2tI=",
                "h1:RMSARNOw4qZx+VmHYnVMGljsFVfCV1P+nJjKrN2XIOI=",
                "h1:U/71jbSbfsfVLxWpSlhyVHh/DnQXQhjoJCGkyongkBA=",
                "h1:WwLLvRE1q95CTGxyTjKpctXJ0ooVs9d22JAQS9fC3uo=",
                "h1:ZtRBSqoyfQAhngjUjM0NRPtj6NdSJ/JBENFwT8D276s=",
                "h1:cfxedZLduhHD1UtqQDjAQZNAEhr/bWDAZ4nU9rSdySg=",
                "h1:i45mo4de0QKOreStMqUQ7qyZL3ucFq42l178Fm5/hMU=",
                "h1:v3SAJKN4D3dOM95xKwgKGIWELe5nUBbyXdb5HNz7icw=",
                "h1:v3vTk/STekrzNc6NG3jL9/05zhvF1QVCgyRRbvSHPcI=",
                "h1:zHgFWtRBgOycqhw8HdLSvMVNWGJtIjOAPYOcAdE7cL0=",
                "zh:09aaf19b0d22726d2378e0e89fbbefc183494d7bd585759d6c4e69ba50951a2f",
                "zh:31575ca9bc0db20337096d178ea73bce3ebca343ed071c67f78cf39f800c9ec6",
                "zh:624fb6ed552abc34a5aaac41e76a373da65ac08e524b09b672f29c60e6ac896a",
                "zh:6a4760d55132b9750ac1a04f6fc32e247034daa999f71452dba9cbca225a529a",
                "zh:768a6047cfb8958e7b0b120c580aa3de6624a7fbb2c56ad6df85cd559ed26ec7",
                "zh:8983c788ba660bcb587e64ff9c3e4323515caf78facbe0abe6432e7aff8df893",
                "zh:8d570eb026a4f00b58a1d36be0ce3c13adf4d973efcd4162b05cb295bbc14257",
                "zh:a2259540854d5f699c36b89244fb202ebb2c219b64669a51072687d04fb47152",
                "zh:aaa51d905b0e80a28e02f9bee2cf6c91ffade7389d77ab9198aa12809ed04955",
                "zh:afb60995e98573facddfb47baedf7e288408680eb00b5d3df570611758947c72",
                "zh:b9a46d852ce53fa037f47537a7de53f37b759ccf211600b7ba44c66ba4b616b7",
                "zh:bafcfeeefcd0dfefeff120b655b45edb0497c4717534ffe5201b3cb556d1ffe6",
                "zh:c3ac24d397eae054aca2290e20943e0c767592cc661c890850c25ac01829308d",
                "zh:eafba4127ebadcc5ed0e427935c66fb5e2da7cfdaae39a66d52f4a50d51faf1e",
                "zh:f39d4bce213ed9bba3474bad468136af08ff6c4c33adaafcc10c1f78067adfe3",
              ]
            }
            """;

        private static final Consumer CONSUMER = Consumer.copy("scanner-consumer").write(SCRIPT, READY);
        private static final Execution SHELL_CLEAN = CONSUMER.maven("shell_clean", SHELLCHECK);
        private static final Execution SHELL_FAILURE = discarded(
            CONSUMER.write(SCRIPT, UNSAFE).maven("shell_failure", SHELLCHECK)
        );
        private static final Execution SHELL_HINT = CONSUMER.write("hint.sh", HINT)
            .maven("shell_hint", SHELLCHECK, REPORT_ONLY);
        private static final Execution CHECKOV_CLEAN = removed("hint.sh").write(SCRIPT, READY)
            .write(DOCKERFILE, CLI_CONTAINER).write("src/main/resources/settings.yaml", SETTINGS)
            .maven("checkov_clean", CHECKOV);
        private static final Execution CHECKOV_FRAMEWORKS = CONSUMER
            .write("infra/kubernetes/configmap.yaml", CONFIG_MAP)
            .write("infra/chart/templates/configmap.yaml", CONFIG_MAP).write("infra/overlay/configmap.yaml", CONFIG_MAP)
            .write("infra/chart/Chart.yaml", CHART).write("infra/overlay/kustomization.yaml", KUSTOMIZATION)
            .write(TERRAFORM_MAIN, RANDOM_ID).maven("checkov_frameworks", CHECKOV);
        private static final Execution CHECKOV_ZONES_OPEN = discarded(
            CONSUMER.write(TERRAFORM_MAIN, ZONES_OPEN).maven("checkov_zones_open", CHECKOV)
        );
        private static final Execution CHECKOV_ZONES_PINNED = CONSUMER.write(TERRAFORM_MAIN, ZONES_PINNED)
            .maven("checkov_zones_pinned", CHECKOV);
        private static final Execution CHECKOV_TERRAFORM = discarded(
            CONSUMER.write(TERRAFORM_MAIN, UNSAFE_BUCKET).maven("checkov_terraform", CHECKOV)
        );
        private static final Execution CHECKOV_PARSE = discarded(
            CONSUMER.write(TERRAFORM_MAIN, BROKEN_BUCKET).maven("checkov_parse", CHECKOV, REPORT_ONLY)
        );
        private static final Execution OPENTOFU_CLEAN = removed(INFRA).write(TOFU_MAIN, TERRAFORM_DATA)
            .write(TOFU_TEST, WHOLE_TEST).maven("opentofu_clean", OPENTOFU);
        private static final Execution OPENTOFU_UNPROVEN = discarded(
            CONSUMER.write(TOFU_MAIN, CONDITIONED).write(TOFU_VALUES, "size = 3\n").write(TOFU_TEST, IDLE_TEST)
                .maven("opentofu_unproven", OPENTOFU)
        );
        private static final Execution OPENTOFU_REFUSED_VALUE = discarded(
            CONSUMER.write(TOFU_VALUES, "size = 10\n").write(TOFU_TEST, REFUSING_TEST)
                .maven("opentofu_refused_value", OPENTOFU)
        );
        private static final Execution OPENTOFU_PROVEN = CONSUMER.write(TOFU_VALUES, "size = 3\n")
            .maven("opentofu_proven", OPENTOFU);
        private static final Execution OPENTOFU_TESTED = removed(INFRA).write("infra/size/main.tf", SIZE)
            .write("infra/size/size.tftest.hcl", TEST).write(TOFU_MAIN, CALLER)
            .write("infra/live/tests/live.tftest.hcl", TEST.replace("  variables { size = 2 }\n", ""))
            .maven("opentofu_tested", OPENTOFU);
        private static final Execution OPENTOFU_FAILED = discarded(
            CONSUMER.write("infra/size/size.tftest.hcl", TEST.replace("== 4", "== 5"))
                .write(TOFU_MAIN, IGNORED_RANGE + CALLER).maven("opentofu_failed", OPENTOFU)
        );
        private static final Execution OPENTOFU_FORMAT = discarded(
            removed(INFRA).write(TOFU_MAIN, UNFORMATTED).maven("opentofu_format", OPENTOFU)
        );
        private static final Execution OPENTOFU_INVALID = discarded(
            CONSUMER.write(TOFU_MAIN, UNDECLARED).maven("opentofu_invalid", OPENTOFU)
        );
        private static final Execution OPENTOFU_TOFU = discarded(
            CONSUMER.write(TOFU_MAIN, TERRAFORM_DATA).write("infra/live/other.tofu", OTHER_TOFU)
                .maven("opentofu_tofu", OPENTOFU)
        );
        private static final Execution OPENTOFU_UNLOCKED = discarded(
            removed("infra/live/other.tofu").write(TOFU_MAIN, PROVIDER).maven("opentofu_unlocked", OPENTOFU)
        );
        private static final Execution OPENTOFU_LOCKED = CONSUMER.write("infra/live/.terraform.lock.hcl", LOCK)
            .write(TOFU_TEST, MOCKED_TEST).maven("opentofu_locked", OPENTOFU);
        private static final Execution OPENTOFU_TARGETED = CONSUMER
            .write("infra/live/tests/targeted.tftest.hcl", TARGETED_TEST).maven("opentofu_targeted", OPENTOFU);
        private static final Execution OPENTOFU_REGISTRY = discarded(
            CONSUMER.edit(TOFU_MAIN, text -> text.replaceFirst(TERRAFORM_SOURCE, REGISTRY_SOURCE))
                .maven("opentofu_registry", OPENTOFU)
        );
        private static final Execution AZURE_CLEAN = removed(INFRA).write("azure-pipelines-verify.yml", PIPELINE)
            .write("ci/steps.yml", STEPS).maven("azure_clean", AZURE);
        private static final Execution AZURE_BROKEN = discarded(
            CONSUMER.write("ci/steps.yml", BROKEN_STEPS).maven("azure_broken", AZURE)
        );
        private static final Execution CHECKOV_FAILURE = discarded(
            removed("ci").delete("azure-pipelines-verify.yml").write(DOCKERFILE, ROOT_CONTAINER)
                .maven("checkov_failure", CHECKOV)
        );
        private static final Execution CHECKOV_OVERRIDE = CONSUMER.write(".checkov.yaml", SOFT_FAIL)
            .maven("checkov_override", CHECKOV, REPORT_ONLY);
        private static final Map<String, Execution> BY_ID = Stream.of(
            SHELL_CLEAN, SHELL_FAILURE, SHELL_HINT, CHECKOV_CLEAN, CHECKOV_FRAMEWORKS, CHECKOV_ZONES_OPEN,
            CHECKOV_ZONES_PINNED, CHECKOV_TERRAFORM, CHECKOV_PARSE, OPENTOFU_CLEAN, OPENTOFU_UNPROVEN,
            OPENTOFU_REFUSED_VALUE, OPENTOFU_PROVEN, OPENTOFU_TESTED, OPENTOFU_FAILED,
            OPENTOFU_FORMAT, OPENTOFU_INVALID, OPENTOFU_TOFU, OPENTOFU_UNLOCKED, OPENTOFU_LOCKED, OPENTOFU_TARGETED,
            OPENTOFU_REGISTRY, AZURE_CLEAN, AZURE_BROKEN, CHECKOV_FAILURE, CHECKOV_OVERRIDE
        ).collect(Collectors.toUnmodifiableMap(Execution::id, Function.identity()));

        @SneakyThrows
        private static Consumer removed(String relative) {
            Harness.delete(CONSUMER.directory().resolve(relative));
            return CONSUMER;
        }

        private static Execution discarded(Execution execution) {
            ScannerEvidence.discard(execution);
            return execution;
        }
    }
}

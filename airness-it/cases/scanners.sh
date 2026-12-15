#!/usr/bin/env sh

run_scanner_cases() {
    new_consumer scanner-consumer
    scanner_consumer="${consumer_directory}"
    printf '#!/bin/sh\nprintf "%%s\\n" ready\n' > "${scanner_consumer}/run.sh"
    run_maven shell_clean scanners "${scanner_consumer}" airness:shellcheck
    expect_exit shell_clean 'scanners: a supported shell script passes the installed goal' 0
    # The consumer's own script, the managed toolchain installer, .airness/toolchain.sh, and the managed scripts of
    # the dev container, .devcontainer/build.sh, .devcontainer/start-docker.sh and .devcontainer/ci-start.sh.
    expect_match shell_clean 'scanners: the shell report names its selected input count' 'ShellCheck: 5 script'

    printf "#!/bin/sh\nvalue=\"hello world\"\necho \$value\n" > "${scanner_consumer}/run.sh"
    run_maven shell_failure scanners "${scanner_consumer}" airness:shellcheck
    expect_exit shell_failure 'scanners: an unsafe expansion fails enforcement' 1
    expect_match shell_failure 'scanners: the actual ShellCheck rule is reported' 'SC2086'
    discard_scanner_evidence shell_failure

    printf '# shell%s source=/dev/null\n. run.sh\n' check > "${scanner_consumer}/hint.sh"
    run_maven shell_hint scanners "${scanner_consumer}" airness:shellcheck -Dairness.enforce=false
    expect_exit shell_hint 'scanners: source redirection fails even in report-only mode' 1
    expect_match shell_hint 'scanners: source redirection names the actual-import requirement' 'actual repository import'
    rm "${scanner_consumer}/hint.sh"
    printf '#!/bin/sh\nprintf "%%s\\n" ready\n' > "${scanner_consumer}/run.sh"

    printf 'FROM alpine:3.22\nUSER 65532\nWORKDIR /application\n' > "${scanner_consumer}/Dockerfile"
    mkdir -p "${scanner_consumer}/src/main/resources"
    printf 'type: recipe\n---\ntype: another-recipe\n' > "${scanner_consumer}/src/main/resources/settings.yaml"
    run_maven checkov_clean scanners "${scanner_consumer}" airness:checkov
    expect_exit checkov_clean 'scanners: a CLI container needs no health endpoint' 0
    expect_no_match checkov_clean 'scanners: application YAML is not parsed as CloudFormation' 'Invalid infrastructure'
    run_scanner_frameworks
    run_opentofu_cases

    printf 'FROM alpine:3.22\nUSER root\nWORKDIR /application\n' > "${scanner_consumer}/Dockerfile"
    run_maven checkov_failure scanners "${scanner_consumer}" airness:checkov
    expect_exit checkov_failure 'scanners: the installed Checkov policy rejects a root runtime' 1
    expect_match checkov_failure 'scanners: the Checkov rule is actionable' 'CKV_DOCKER_8'
    discard_scanner_evidence checkov_failure
    printf 'soft-fail: true\n' > "${scanner_consumer}/.checkov.yaml"
    run_maven checkov_override scanners "${scanner_consumer}" airness:checkov -Dairness.enforce=false
    expect_exit checkov_override 'scanners: a native policy override cannot create a pass' 1
    expect_match checkov_override 'scanners: the override refusal explains ownership' 'configuration belongs to Airness'
    rm "${scanner_consumer}/.checkov.yaml" "${scanner_consumer}/Dockerfile"

    run_scanner_lifecycle

    new_consumer scanner-spring-parent
    perl -0pi -e 's{<artifactId>airness-parent-java</artifactId>}{<artifactId>airness-parent-spring-boot</artifactId>}' \
        "${consumer_directory}/pom.xml"
    printf '#!/bin/sh\nprintf "%%s\\n" ready\n' > "${consumer_directory}/run.sh"
    run_maven scanners_spring scanners "${consumer_directory}" airness:shellcheck airness:checkov
    expect_exit scanners_spring 'scanners: the Spring parent supplies the same mandatory scanner policy' 0

    run_generic_rule_cases
}

run_scanner_lifecycle() {
    new_consumer scanner-lifecycle
    scanner_consumer="${consumer_directory}"
    printf "#!/bin/sh\nvalue=\"two words\"\necho \$value\n" > "${scanner_consumer}/run.sh"
    run_maven shell_bound scanners "${scanner_consumer}" clean verify -Pextended
    expect_exit shell_bound 'scanners: inherited Extended execution rejects shell defects' 1
    expect_match shell_bound 'scanners: the shell goal is bound in the parent' \
        'shellcheck \(airness-shell-and-iac\)'
    expect_no_match shell_bound 'scanners: shell defects stop before Qodana' \
        'qodana \(airness-qodana\)'
    discard_scanner_evidence shell_bound
    printf '#!/bin/sh\nprintf "%%s\\n" ready\n' > "${scanner_consumer}/run.sh"
    printf 'FROM alpine:3.22\nUSER root\n' > "${scanner_consumer}/Dockerfile"
    run_maven checkov_bound scanners "${scanner_consumer}" clean verify -Pextended
    expect_exit checkov_bound 'scanners: inherited Extended execution rejects IaC defects' 1
    expect_match checkov_bound 'scanners: the IaC goal is bound in the parent' \
        'checkov \(airness-shell-and-iac\)'
    expect_no_match checkov_bound 'scanners: IaC defects stop before Qodana' \
        'qodana \(airness-qodana\)'
    discard_scanner_evidence checkov_bound
}

run_scanner_frameworks() {
    mkdir -p "${scanner_consumer}/infra/kubernetes" "${scanner_consumer}/infra/chart/templates" \
        "${scanner_consumer}/infra/overlay" "${scanner_consumer}/infra/terraform"
    cat > "${scanner_consumer}/infra/kubernetes/configmap.yaml" <<'YAML'
apiVersion: v1
kind: ConfigMap
metadata:
  name: settings
  namespace: scanner
data:
  image: ordinary-configuration-data
YAML
    cp "${scanner_consumer}/infra/kubernetes/configmap.yaml" "${scanner_consumer}/infra/chart/templates/configmap.yaml"
    cp "${scanner_consumer}/infra/kubernetes/configmap.yaml" "${scanner_consumer}/infra/overlay/configmap.yaml"
    printf 'apiVersion: v2\nname: scanner\nversion: 0.1.0\n' > "${scanner_consumer}/infra/chart/Chart.yaml"
    printf 'resources:\n  - configmap.yaml\n' > "${scanner_consumer}/infra/overlay/kustomization.yaml"
    printf 'resource "random_id" "value" {\n  byte_length = 8\n}\n' > "${scanner_consumer}/infra/terraform/main.tf"
    run_maven checkov_frameworks scanners "${scanner_consumer}" airness:checkov
    expect_exit checkov_frameworks 'scanners: real Terraform Kubernetes Helm and Kustomize inputs pass' 0
    for scanner_framework in terraform kubernetes helm kustomize; do
        expect_match checkov_frameworks "scanners: ${scanner_framework} is actually invoked" "Checkov ${scanner_framework}:"
    done
    run_scanner_zone_identity
    printf 'resource "aws_s3_bucket" "unsafe" {\n  bucket = "airness-scanner-fixture"\n}\n' \
        > "${scanner_consumer}/infra/terraform/main.tf"
    run_maven checkov_terraform scanners "${scanner_consumer}" airness:checkov
    expect_exit checkov_terraform 'scanners: real Terraform security findings block verification' 1
    expect_match checkov_terraform 'scanners: Terraform findings retain their Checkov identifiers' 'CKV.*AWS_'
    discard_scanner_evidence checkov_terraform
    printf 'resource "aws_s3_bucket" "broken" {\n' > "${scanner_consumer}/infra/terraform/main.tf"
    run_maven checkov_parse scanners "${scanner_consumer}" airness:checkov -Dairness.enforce=false
    expect_exit checkov_parse 'scanners: an IaC parse failure is never report-only success' 1
    expect_match checkov_parse 'scanners: the parse failure is what fails the scan' 'parsing[_ ]errors'
    discard_scanner_evidence checkov_parse
    rm -rf "${scanner_consumer}/infra"
}

run_opentofu_cases() {
    opentofu_module="${scanner_consumer}/infra/live"
    mkdir -p "${opentofu_module}"
    printf 'resource "terraform_data" "value" {\n  input = "ready"\n}\n' > "${opentofu_module}/main.tf"
    run_maven opentofu_clean scanners "${scanner_consumer}" airness:opentofu
    expect_exit opentofu_clean 'opentofu: a formatted valid root module passes' 0
    expect_match opentofu_clean 'opentofu: the root module is found' 'OpenTofu: 1 root module'

    printf 'resource "terraform_data" "value" {\n  input   = "ready"\n}\n' > "${opentofu_module}/main.tf"
    run_maven opentofu_format scanners "${scanner_consumer}" airness:opentofu
    expect_exit opentofu_format 'opentofu: an unformatted file fails' 1
    expect_match opentofu_format 'opentofu: the unformatted file is named' 'infra/live/main.tf: not in the canonical'
    discard_scanner_evidence opentofu_format

    printf 'resource "terraform_data" "value" {\n  input = var.missing\n}\n' > "${opentofu_module}/main.tf"
    run_maven opentofu_invalid scanners "${scanner_consumer}" airness:opentofu
    expect_exit opentofu_invalid 'opentofu: an invalid reference fails validation' 1
    expect_match opentofu_invalid 'opentofu: the validation error names its line' \
        'infra/live/main.tf:2: error: Reference to undeclared input variable'
    discard_scanner_evidence opentofu_invalid

    printf 'resource "terraform_data" "value" {\n  input = "ready"\n}\n' > "${opentofu_module}/main.tf"
    printf 'resource "terraform_data" "other" {}\n' > "${opentofu_module}/other.tofu"
    run_maven opentofu_tofu scanners "${scanner_consumer}" airness:opentofu
    expect_exit opentofu_tofu 'opentofu: a .tofu file fails' 1
    expect_match opentofu_tofu 'opentofu: the .tofu file is named' 'infra/live/other.tofu: a .tofu file'
    discard_scanner_evidence opentofu_tofu
    rm "${opentofu_module}/other.tofu"

    cat > "${opentofu_module}/main.tf" <<'HCL'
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
HCL
    run_maven opentofu_unlocked scanners "${scanner_consumer}" airness:opentofu
    expect_exit opentofu_unlocked 'opentofu: a provider without a committed lock file fails' 1
    expect_match opentofu_unlocked 'opentofu: the read-only lock is what refuses' \
        'infra/live: Provider dependency changes detected'
    discard_scanner_evidence opentofu_unlocked

    write_opentofu_lock "${opentofu_module}/.terraform.lock.hcl"
    run_maven opentofu_locked scanners "${scanner_consumer}" airness:opentofu
    expect_exit opentofu_locked 'opentofu: a provider pinned by the committed lock file initializes and validates' 0

    perl -pi -e 's{"hashicorp/random"}{"registry.terraform.io/hashicorp/random"}' "${opentofu_module}/main.tf"
    run_maven opentofu_registry scanners "${scanner_consumer}" airness:opentofu
    expect_exit opentofu_registry 'opentofu: the Terraform registry is refused' 1
    expect_match opentofu_registry 'opentofu: the refusal names the file' 'infra/live/main.tf: names registry.terraform.io'
    discard_scanner_evidence opentofu_registry
    rm -rf "${scanner_consumer}/infra"
}

write_opentofu_lock() {
    cat > "$1" <<'HCL'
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
HCL
}

run_scanner_zone_identity() {
    cat > "${scanner_consumer}/infra/terraform/main.tf" <<'HCL'
data "aws_availability_zones" "selected" {
  state = "available"
  filter {
    name   = "opt-in-status"
    values = ["opt-in-not-required"]
  }
}
HCL
    run_maven checkov_zones_open scanners "${scanner_consumer}" airness:checkov
    expect_exit checkov_zones_open 'scanners: an attribute filter still permits silent zone expansion' 1
    expect_match checkov_zones_open 'scanners: the new availability-zone rule is enforced' 'CKV_AWS_394'
    discard_scanner_evidence checkov_zones_open

    cat > "${scanner_consumer}/infra/terraform/main.tf" <<'HCL'
data "aws_availability_zones" "selected" {
  state = "available"
  filter {
    name   = "zone-id"
    values = ["euc1-az1", "euc1-az2"]
  }
}
HCL
    run_maven checkov_zones_pinned scanners "${scanner_consumer}" airness:checkov
    expect_exit checkov_zones_pinned 'scanners: explicitly selected zone identities pass' 0
    expect_no_match checkov_zones_pinned 'scanners: pinned identities clear the availability-zone finding' 'CKV_AWS_394'
}

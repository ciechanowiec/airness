package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpentofuInputsTest {

    private static final String RESOURCE = "resource \"terraform_data\" \"value\" {}\n";
    private static final String MAIN = "main.tf";

    @Test
    @SneakyThrows
    void findsNothingToCheckInARepositoryWithoutConfiguration(@TempDir Path root) {
        OpentofuInputs inputs = inputs(root, List.of(write(root, "README.md", "tf\n")));

        assertFalse(inputs.present());
        assertEquals(List.of(), inputs.modules());
        assertEquals(List.of(), inputs.problems());
    }

    @Test
    @SneakyThrows
    void treatsTheRepositoryRootAsAModule(@TempDir Path root) {
        OpentofuInputs inputs = inputs(root, List.of(write(root, MAIN, RESOURCE)));

        assertTrue(inputs.present());
        assertEquals(List.of(Path.of("")), inputs.modules());
    }

    @Test
    @SneakyThrows
    void leavesOutModulesThatAnotherCallsByALocalSourceInHcl(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "infra/live/main.tf", "module \"network\" {\n  source = \"../modules/network\"\n}\n"),
            write(root, "infra/live/variables.tf", "variable \"name\" {}\n"),
            write(root, "infra/modules/network/main.tf", "module \"subnet\" {\n  source   = \"./subnet\"\n}\n"),
            write(root, "infra/modules/network/subnet/main.tf", RESOURCE),
            write(root, "infra/other/main.tf", RESOURCE)
        );

        assertEquals(List.of(Path.of("infra/live"), Path.of("infra/other")), inputs(root, files).modules());
    }

    @Test
    @SneakyThrows
    void leavesOutModulesThatAnotherCallsByALocalSourceInJson(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "live/main.tf.json", "{\"module\":{\"shared\":{\"source\" : \"../shared\"}}}\n"),
            write(root, "shared/main.tf.json", "{\"resource\":{}}\n")
        );

        assertEquals(List.of(Path.of("live")), inputs(root, files).modules());
    }

    @Test
    @SneakyThrows
    void keepsAModuleCalledFromARegistryAsARoot(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "live/main.tf", "module \"vpc\" {\n  source = \"terraform-aws-modules/vpc/aws\"\n}\n"),
            write(root, "vpc/main.tf", RESOURCE)
        );

        assertEquals(List.of(Path.of("live"), Path.of("vpc")), inputs(root, files).modules());
    }

    @Test
    @SneakyThrows
    void refusesTofuFilesInBothSpellings(@TempDir Path root) {
        List<Path> files = List.of(write(root, "a/main.tofu", RESOURCE), write(root, "b/main.tofu.json", "{}\n"));
        OpentofuInputs inputs = inputs(root, files);

        assertTrue(inputs.present());
        List<String> problems = inputs.problems();
        assertEquals(2, problems.size());
        assertTrue(problems.getFirst().startsWith("a/main.tofu: a .tofu file is read by OpenTofu alone"));
        assertTrue(problems.getLast().startsWith("b/main.tofu.json: "));
    }

    @Test
    @SneakyThrows
    void refusesTheTerraformRegistryInConfigurationAndLockFiles(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "hcl/main.tf", requiring("registry.terraform.io/hashicorp/random")),
            write(
                root, "json/main.tf.json",
                "{\"terraform\":{\"required_providers\":{\"random\":"
                    + "{\"source\":\"registry.terraform.io/hashicorp/random\"}}}}\n"
            ),
            write(root, "lock/.terraform.lock.hcl", "provider \"registry.terraform.io/hashicorp/random\" {}\n"),
            write(root, "clean/main.tf", requiring("hashicorp/random")),
            write(root, "clean/.terraform.lock.hcl", "provider \"registry.opentofu.org/hashicorp/random\" {}\n"),
            write(root, "docs/notes.md", "registry.terraform.io\n")
        );

        List<String> problems = inputs(root, files).problems();

        assertEquals(
            List.of("hcl/main.tf", "json/main.tf.json", "lock/.terraform.lock.hcl"),
            problems.stream().map(problem -> problem.substring(0, problem.indexOf(':'))).toList()
        );
        assertTrue(problems.getFirst().contains("registry.opentofu.org"));
    }

    @Test
    @SneakyThrows
    void refusesTheVersionRangeOpenTofuIgnoresAndAdmitsTheOneItEnforces(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "hcl/main.tf", "terraform {\n  required_version = \">= 1.10\"\n}\n"),
            write(root, "json/main.tf.json", "{\"terraform\": {\n  \"required_version\": \">= 1.10\"\n}}\n"),
            write(root, "kept/main.tf", "language {\n  compatible_with {\n    opentofu = \">= 1.12\"\n  }\n}\n"),
            write(root, "said/main.tf", "# required_version is ignored\n" + RESOURCE)
        );

        List<String> problems = inputs(root, files).problems();

        assertEquals(
            List.of("hcl/main.tf", "json/main.tf.json"),
            problems.stream().map(problem -> problem.substring(0, problem.indexOf(':'))).toList()
        );
        assertTrue(problems.getFirst().contains("language { compatible_with { opentofu = \"<range>\" } }"));
    }

    @Test
    @SneakyThrows
    void findsTheModuleEveryTestFileRunsIn(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "live/main.tf", "module \"policy\" {\n  source = \"../policy\"\n}\n"),
            write(root, "live/tests/live.tftest.hcl", "run \"a\" {\n  module {\n    source = \"./setup\"\n  }\n}\n"),
            write(root, "live/setup/main.tf", RESOURCE),
            write(root, "policy/main.tf", RESOURCE),
            write(root, "policy/policy.tofutest.hcl", "run \"a\" {}\n"),
            write(root, "json/main.tf", RESOURCE),
            write(root, "json/some.tftest.json", "{}\n"),
            write(root, "tests/main.tf", RESOURCE),
            write(root, "tests/own.tftest.hcl", "run \"a\" {}\n")
        );
        OpentofuInputs inputs = inputs(root, files);

        assertEquals(
            List.of(Path.of("json"), Path.of("live"), Path.of("policy"), Path.of("tests")), inputs.tested()
        );
        assertEquals(
            List.of(Path.of("json"), Path.of("live"), Path.of("tests")), inputs.modules(),
            "a module a configuration or a test calls is no root module"
        );
    }

    @Test
    @SneakyThrows
    void runsTheTestsOfTheRepositoryRootThere(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "main.tf", RESOURCE), write(root, "tests/root.tftest.hcl", "run \"a\" {}\n")
        );

        assertEquals(List.of(Path.of("")), inputs(root, files).tested());
    }

    @Test
    @SneakyThrows
    void findsACallWrittenOnOneLineAndNoOtherSource(@TempDir Path root) {
        List<Path> files = List.of(
            write(root, "live/main.tf", "module \"policy\" { source = \"../policy\" }\n"),
            write(root, "live/live.tftest.hcl", "run \"a\" {\n  module { source = \"./setup\" }\n}\n"),
            write(root, "live/setup/main.tf", RESOURCE),
            write(root, "policy/main.tf.json", "{\"module\": {\"key\": {\"source\": \"../key\"}}}\n"),
            write(root, "key/main.tf", "resource \"aws_s3_object\" \"page\" {\n  source = \"../site\"\n}\n"),
            write(root, "site/main.tf", RESOURCE)
        );

        assertEquals(List.of(Path.of("live"), Path.of("site")), inputs(root, files).modules());
    }

    @Test
    @SneakyThrows
    void keepsARootModuleTheTestOfAnotherOneNames(@TempDir Path root) {
        String run = "run \"a\" {\n  module {\n    source = \"%s\"\n  }\n}\n";
        List<Path> files = List.of(
            write(root, "stage/main.tf", RESOURCE),
            write(root, "stage/a.tftest.hcl", run.formatted("../prod") + run.formatted("../testing/setup")),
            write(root, "prod/main.tf", "module \"app\" {\n  source = \"../app\"\n}\n"),
            write(root, "prod/.terraform.lock.hcl", ""), write(root, "testing/setup/main.tf", RESOURCE),
            write(root, "app/main.tf", RESOURCE), write(root, "app/.terraform.lock.hcl", "")
        );

        assertEquals(List.of(Path.of("prod"), Path.of("stage")), inputs(root, files).modules());
    }

    @Test
    @SneakyThrows
    void leavesOutATestFileTheOneForOpenTofuReplaces(@TempDir Path root) {
        Path replaced = write(root, "live/some.tftest.hcl", "run \"a\" {}\n");
        Path replacing = write(root, "live/some.tofutest.hcl", "run \"a\" {}\n");
        Path other = write(root, "live/tests/some.tftest.hcl", "run \"a\" {}\n");
        Path json = write(root, "live/some.tftest.json", "{}\n");
        List<Path> files = List.of(write(root, "live/main.tf", RESOURCE), replaced, replacing, other, json);

        assertEquals(
            Map.of(Path.of("live"), List.of(replacing, other, json)), inputs(root, files).suites(),
            "OpenTofu passes over a .tftest file beside a .tofutest file of the same name and syntax alone"
        );
    }

    private static String requiring(String source) {
        return """
            terraform {
              required_providers {
                random = {
                  source = "%s"
                }
              }
            }
            """.formatted(source);
    }

    private static OpentofuInputs inputs(Path root, List<Path> files) {
        return new OpentofuInputs(root, files);
    }

    @SneakyThrows
    private static Path write(Path root, String relative, String content) {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }
}

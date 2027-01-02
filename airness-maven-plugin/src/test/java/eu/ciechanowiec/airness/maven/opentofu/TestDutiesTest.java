package eu.ciechanowiec.airness.maven.opentofu;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A root module is planned whole, a condition is shown to refuse, and any other run checks something.
 */
class TestDutiesTest {

    private static final Path LIVE = Path.of("infra/live");
    private static final Path SIZE = Path.of("infra/size");
    private static final String MAIN = "infra/live/main.tf";
    private static final String VALUES = "infra/live/terraform.tfvars";
    private static final String TEST = "infra/live/live.tftest.hcl";
    private static final String WHOLE = "run \"plans\" {\n  command = plan\n}\n";
    private static final String LOCK = "provider \"registry.opentofu.org/hashicorp/aws\" {\n  version = \"6.0.0\"\n}\n";
    private static final String RESOURCE = "resource \"terraform_data\" \"value\" {}\n";
    private static final String VARIABLE = """
        variable "size" {
          validation {
            condition     = var.size > 0
            error_message = "Not positive."
          }
          validation {
            condition     = var.size < 9
            error_message = "Too large."
          }
        }
        """;
    private static final String CONDITIONS = """
        check "healthy" {
          assert {
            condition     = var.size > 1
            error_message = "Unhealthy."
          }
        }
        resource "terraform_data" "value" {
          lifecycle {
            precondition {
              condition     = var.size > 1
              error_message = "No."
            }
          }
        }
        data "external" "answer" {
          lifecycle {
            postcondition {
              condition     = self.result != ""
              error_message = "No."
            }
          }
        }
        ephemeral "random_password" "secret" {
          lifecycle {
            precondition {
              condition     = var.size > 1
              error_message = "No."
            }
          }
        }
        output "size" {
          value = var.size
          precondition {
            condition     = var.size > 1
            error_message = "No."
          }
        }
        """;

    private final Path root;

    TestDutiesTest(@TempDir Path root) {
        this.root = root;
    }

    @Test
    void refusesARootModuleNoTestPlans() {
        this.write(MAIN, RESOURCE);

        List<String> findings = this.findings(Map.of());

        assertAll(
            () -> assertEquals(1, findings.size()),
            () -> assertTrue(findings.getFirst().startsWith("infra/live: no test plans this root module whole"))
        );
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "run \"plans\" { command = plan }\n",
            "run \"applies\" {}\n",
            "run \"asserts\" {\n  command = plan\n  assert {\n    condition = var.size == 2\n  }\n}\n",
            "variables {\n  other = 1\n}\nrun \"plans\" {\n  plan_options {\n    refresh = false\n  }\n}\n",
            "override_resource {\n  target = terraform_data.value\n}\nrun \"plans\" {}\n"
        }
    )
    void admitsARunThatPlansTheModuleWhole(String test) {
        this.write(MAIN, RESOURCE);
        this.write(VALUES, "size = 2\n");

        assertEquals(List.of(), this.findings(Map.of(LIVE, List.of(this.write(TEST, test)))));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "run \"part\" {\n  plan_options {\n    target = [terraform_data.value]\n  }\n%s}\n",
            "run \"part\" {\n  plan_options {\n    mode = refresh-only\n  }\n%s}\n",
            "run \"part\" {\n  module {\n    source = \"../size\"\n  }\n%s}\n",
            "run \"part\" {\n  override_module {\n    target = module.size\n  }\n%s}\n",
            "override_module {\n  target = module.size\n}\nrun \"part\" {\n%s}\n",
            "variables {\n  size = 3\n}\nrun \"part\" {\n%s}\n",
            "run \"part\" {\n  variables {\n    size = 3\n  }\n%s}\n",
            "run \"part\" {\n  expect_failures = [check.healthy]\n%s}\n"
        }
    )
    void refusesARunThatLeavesOutOrReplacesAPartOfTheModule(String test) {
        this.write(MAIN, RESOURCE);
        this.write(VALUES, "size = 2\n");
        Path file = this.write(TEST, test.formatted("  assert {\n    condition = var.size == 2\n  }\n"));

        List<String> findings = this.findings(Map.of(LIVE, List.of(file)));

        assertEquals(
            List.of("infra/live: no test plans this root module whole"), findings.stream().map(TestDutiesTest::head)
                .toList()
        );
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "%1$s%2$s", "%1$s%2$smock_provider \"random\" {}\n",
            "%1$s%2$soverride_data {\n  target = data.aws_caller_identity.current\n}\n"
        }
    )
    void admitsAPlanWithEachRealAwsProviderOfTheRootKeptFromAnyAccount(String providers) {
        this.awsRoot();
        Path test = this.write(
            TEST, providers.formatted(aws(""), aws("  alias = \"us_east_1\"\n  max_retries = 1\n")) + WHOLE
        );

        assertEquals(List.of(), this.findings(Map.of(LIVE, List.of(test))));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "mock_provider \"aws\" {}\nmock_provider \"aws\" {\n  alias = \"us_east_1\"\n}\n", "", "%1$s",
            "%1$s%2$smock_provider \"aws\" {\n  alias = \"mocked\"\n}\n", "%1$s%3$s", "%1$s%4$s", "%1$s%5$s",
            "%1$sprovider \"aws\" {\n  alias = \"us_east_1\"\n}\n"
        }
    )
    void refusesAPlanWithAMockedAMissingOrAReachingAwsProvider(String providers) {
        this.awsRoot();
        String alias = "  alias = \"us_east_1\"\n";
        String test = providers.formatted(
            aws(""), aws(alias), aws(alias).replace("\"none\"", "\"AKIA\""), aws(alias + "  profile = \"live\"\n"),
            aws(alias + "  assume_role {\n    role_arn = \"arn\"\n  }\n")
        ) + "run \"plans\" {\n  assert {\n    condition = true\n  }\n}\n";

        List<String> findings = this.findings(Map.of(LIVE, List.of(this.write(TEST, test))));

        assertAll(
            () -> assertEquals(1, findings.size(), findings::toString),
            () -> assertTrue(
                findings.getFirst().contains("provider \"aws\" and provider \"aws\" with alias = \"us_east_1\""),
                findings::toString
            )
        );
    }

    @Test
    void readsTheAwsProvidersOfTheJsonSyntaxAndLeavesAModuleTestItsMocks() {
        this.write("infra/live/.terraform.lock.hcl", LOCK);
        this.write("infra/live/main.tf.json", "{\"module\": {\"size\": {\"source\": \"../size\"}}}\n");
        this.write("infra/size/main.tf", RESOURCE);
        String real = "{\"region\": \"eu-central-1\", \"access_key\": \"none\", \"secret_key\": \"none\","
            + " \"skip_credentials_validation\": true, \"skip_metadata_api_check\": true,"
            + " \"skip_requesting_account_id\": true}";
        Path whole = this.write(
            "infra/live/a.tftest.json", "{\"provider\": {\"aws\": " + real + "}, \"run\": {\"plans\": {}}}\n"
        );
        Path mocked = this.write(
            "infra/size/size.tftest.hcl",
            "mock_provider \"aws\" {}\nrun \"sizes\" {\n  assert {\n    condition = true\n  }\n}\n"
        );

        assertEquals(List.of(), this.findings(Map.of(LIVE, List.of(whole), SIZE, List.of(mocked))));
    }

    private void awsRoot() {
        this.write("infra/live/.terraform.lock.hcl", LOCK);
        this.write(
            MAIN, "provider \"aws\" {\n  region = \"eu-central-1\"\n}\nprovider \"aws\" {\n  alias = \"us_east_1\"\n}\n"
                + RESOURCE
        );
    }

    private static String aws(String more) {
        return """
            provider "aws" {
              region                      = "eu-central-1"
              access_key                  = "none"
              secret_key                  = "none"
              skip_credentials_validation = true
              skip_metadata_api_check     = true
              skip_requesting_account_id  = true
            %s}
            """.formatted(more);
    }

    @Test
    void refusesValuesOfTheTestsDirectoryInPlaceOfTheCommittedOnes() {
        this.write(MAIN, RESOURCE);
        this.write("infra/live/live.auto.tfvars.json", "{\"hosts\": {\"site\": \"a.example\"}, \"size\": 2}\n");
        Path test = this.write("infra/live/tests/live.tftest.hcl", WHOLE);
        Map<Path, List<Path>> suites = Map.of(LIVE, List.of(test));

        assertEquals(List.of(), this.findings(suites));

        this.write("infra/live/tests/terraform.tfvars", "hosts = {}\n");
        assertEquals(
            List.of(
                "infra/live/tests/live.tftest.hcl:1: the run plans proves nothing",
                "infra/live: no test plans this root module whole"
            ),
            this.findings(suites).stream().map(TestDutiesTest::head).toList()
        );
    }

    @Test
    void refusesEveryKindOfConditionNoTestBreaksOnceForEachAddress() {
        this.write(MAIN, VARIABLE + CONDITIONS);
        Path test = this.write(TEST, WHOLE);

        List<String> findings = this.findings(Map.of(LIVE, List.of(test)));

        assertEquals(
            List.of(
                "infra/live/main.tf:11: no test makes the check of check.healthy fail",
                "infra/live/main.tf:19: no test makes the precondition of terraform_data.value fail",
                "infra/live/main.tf:27: no test makes the postcondition of data.external.answer fail",
                "infra/live/main.tf:2: no test makes the validation of var.size fail",
                "infra/live/main.tf:35: no test makes the precondition of ephemeral.random_password.secret fail",
                "infra/live/main.tf:43: no test makes the precondition of output.size fail"
            ),
            findings.stream().map(TestDutiesTest::head).toList()
        );
    }

    @Test
    void admitsAConditionARunInItsModuleBreaks() {
        this.write(MAIN, "module \"size\" {\n  source = \"../size\"\n}\n");
        this.write("infra/size/main.tf", VARIABLE);
        String broken = "run \"refuses\" {\n%s  expect_failures = [\n    var.size,\n  ]\n}\n";
        Path elsewhere = this.write(TEST, WHOLE + broken.formatted(""));
        Path called = this.write(
            "infra/live/called.tftest.hcl", broken.formatted("  module {\n    source = \"../size\"\n  }\n")
        );
        Path beside = this.write("infra/size/size.tftest.hcl", broken.formatted(""));

        assertAll(
            () -> assertEquals(
                List.of("infra/size/main.tf:2: no test makes the validation of var.size fail"),
                this.findings(Map.of(LIVE, List.of(elsewhere))).stream().map(TestDutiesTest::head).toList(),
                "a run expects failures of the module it runs in alone"
            ),
            () -> assertEquals(List.of(), this.findings(Map.of(LIVE, List.of(elsewhere, called)))),
            () -> assertEquals(List.of(), this.findings(Map.of(LIVE, List.of(elsewhere), SIZE, List.of(beside))))
        );
    }

    @Test
    void admitsTheJsonSyntaxOfConfigurationAndTest() {
        this.write(
            "infra/live/main.tf.json",
            "{\"variable\": {\"size\": {\"validation\": [{\"condition\": \"${var.size > 0}\"}]}}}\n"
        );
        Path whole = this.write("infra/live/a.tftest.json", "{\"run\": {\"plans\": {\"command\": \"plan\"}}}\n");
        Path refused = this.write(
            "infra/live/b.tofutest.json", "{\"run\": {\"refuses\": {\"expect_failures\": [\"var.size\"]}}}\n"
        );

        assertAll(
            () -> assertEquals(List.of(), this.findings(Map.of(LIVE, List.of(whole, refused)))),
            () -> assertEquals(
                List.of("infra/live/main.tf.json: no test makes the validation of var.size fail"),
                this.findings(Map.of(LIVE, List.of(whole))).stream().map(TestDutiesTest::head).toList()
            )
        );
    }

    @Test
    void refusesARunThatProvesNothingUnlessAnotherReadsIt() {
        this.write(MAIN, "module \"size\" {\n  source = \"../size\"\n}\n");
        this.write("infra/size/main.tf", RESOURCE);
        Path live = this.write(TEST, WHOLE);
        Path size = this.write(
            "infra/size/size.tftest.hcl", """
                run "setup" {
                  module {
                    source = "./setup"
                  }
                }

                run "unread" {}

                run "total" {}

                run "reads" {
                  variables {
                    name = "a-${run.setup.name}"
                    size = 3 - run.total.size
                    same = run.unread2.name
                  }
                  assert {
                    condition     = output.name == "run-unread"
                    error_message = "No."
                  }
                }
                """
        );

        assertEquals(
            List.of("infra/size/size.tftest.hcl:7: the run unread proves nothing"),
            this.findings(Map.of(LIVE, List.of(live), SIZE, List.of(size))).stream().map(TestDutiesTest::head).toList()
        );
    }

    @Test
    void namesTheRepositoryRootWhenItIsTheRootModule() {
        Path file = this.write("main.tf", RESOURCE);

        List<String> findings
            = new TestDuties(this.root, List.of(file), List.of(Path.of("")), Map.of()).findings();

        assertTrue(findings.getFirst().startsWith(".: no test plans"));
    }

    private static String head(String finding) {
        return finding.substring(0, finding.indexOf(';'));
    }

    @SneakyThrows
    private List<String> findings(Map<Path, List<Path>> suites) {
        try (Stream<Path> files = Files.walk(this.root)) {
            return new TestDuties(this.root, files.filter(Files::isRegularFile).toList(), List.of(LIVE), suites)
                .findings();
        }
    }

    @SneakyThrows
    private Path write(String relative, String content) {
        Path file = this.root.resolve(relative);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }
}

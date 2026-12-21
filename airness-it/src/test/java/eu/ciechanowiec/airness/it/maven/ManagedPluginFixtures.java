package eu.ciechanowiec.airness.it.maven;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Files;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The consumer that opts into the optional plugins the harness manages, with a unit test and an integration test that
 * each cover one branch, and every build of it, run once, in this order, when the first test reaches one: the
 * verification of both test phases, two invocations that lose and restore a branch, and three that fail, report or
 * find no integration test.
 */
@UtilityClass
final class ManagedPluginFixtures {

    private static final String FIXTURE = "managed-plugins/";
    private static final String INTEGRATION_TEST = "src/test/java/org/sample/DecisionIT.java";
    private static final String EVIDENCE = "target/airness/spring-context.evidence";
    private static final String CHECK = "managed-plugins-check.py";
    private static final String INTEGRATION = "failsafe:integration-test";
    private static final String FAILSAFE_VERIFY = "failsafe:verify";
    private static final String FIRST_ASSERTION = "assertEquals(0,";
    private static final String FAILING_ASSERTION = "assertEquals(1,";

    /**
     * The verification of both test phases with the native integration test skip refused.
     *
     * @return the finished build
     */
    static Execution optionalPlugins() {
        return Run.OPTIONAL;
    }

    /**
     * The check of the coverage and the assembled archive that verification left.
     *
     * @return the finished check
     */
    static Execution optionalPluginsCheck() {
        return Run.OPTIONAL_CHECK;
    }

    /**
     * The verification whose integration test covers the branch the unit test already covers.
     *
     * @return the finished build
     */
    static Execution missingBranch() {
        return Run.MISSING_BRANCH;
    }

    /**
     * Whether the Spring evidence an earlier invocation left was gone after the verification that lost a branch.
     *
     * @return whether it was gone
     */
    static boolean staleEvidenceCleared() {
        return Run.EVIDENCE_CLEARED;
    }

    /**
     * The verification with the integration test restored.
     *
     * @return the finished build
     */
    static Execution combined() {
        return Run.COMBINED;
    }

    /**
     * The check of the coverage the restored verification left.
     *
     * @return the finished check
     */
    static Execution combinedCheck() {
        return Run.COMBINED_CHECK;
    }

    /**
     * The integration tests run with a failing assertion.
     *
     * @return the finished build
     */
    static Execution integrationFailure() {
        return Run.FAILURE;
    }

    /**
     * The integration tests run with the failing assertion in report-only mode.
     *
     * @return the finished build
     */
    static Execution integrationReportOnly() {
        return Run.REPORT_ONLY;
    }

    /**
     * The integration tests run with no integration test left.
     *
     * @return the finished build
     */
    static Execution integrationEmpty() {
        return Run.EMPTY;
    }

    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("managed-plugins")
            .copyFrom(Harness.fixture(FIXTURE + "Decision.java"), "src/main/java/org/sample/Decision.java")
            .copyFrom(Harness.fixture(FIXTURE + "DecisionTest.java"), "src/test/java/org/sample/DecisionTest.java")
            .copyFrom(Harness.fixture(FIXTURE + "DecisionIT.java"), INTEGRATION_TEST)
            .copyFrom(Harness.fixture(FIXTURE + "distribution.xml"), "src/assembly/distribution.xml")
            .write("src/additional-resources/plugin-resource.txt", "Managed Build Helper resource.\n")
            .edit("pom.xml", pom -> pom.replace("</project>", "\n" + plugins() + "\n</project>"))
            .prepare("setup_plugins", "--quiet", "process-resources", "-Pformat");
        private static final Execution OPTIONAL = CONSUMER.maven(
            "optional_plugins", "clean", "verify", "-DskipITs=true"
        );
        private static final Execution OPTIONAL_CHECK = CONSUMER.check(
            "optional_plugins_check", CHECK, CONSUMER.directory().toString()
        );
        // Both phases first cover the unchanged production class, and the next invocation deliberately loses one
        // branch.
        private static final Execution MISSING_BRANCH = CONSUMER.write(EVIDENCE, "stale.Application\nopen GET /stale\n")
            .edit(INTEGRATION_TEST, Run::enabledAgain)
            .maven("incremental_missing_branch", "verify");
        private static final boolean EVIDENCE_CLEARED = !Files.exists(CONSUMER.directory().resolve(EVIDENCE));
        private static final Execution COMBINED = restored().maven("incremental_combined", "verify");
        private static final Execution COMBINED_CHECK = CONSUMER.check(
            "incremental_combined_check", CHECK, CONSUMER.directory().toString()
        );
        private static final Execution FAILURE = CONSUMER
            .edit(INTEGRATION_TEST, test -> ConsumerSteps.replaceFirst(test, FIRST_ASSERTION, FAILING_ASSERTION))
            .maven("integration_failure", "compiler:testCompile", INTEGRATION, FAILSAFE_VERIFY);
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "integration_report_only", "-Dairness.enforce=false", INTEGRATION, FAILSAFE_VERIFY
        );
        private static final Execution EMPTY = CONSUMER.delete(INTEGRATION_TEST).delete(
            "target/test-classes/org/sample/DecisionIT.class"
        ).maven("integration_empty", INTEGRATION, FAILSAFE_VERIFY);

        // The fixture is a document of its own, so it is indented one level to sit inside the project element.
        @SneakyThrows
        private static String plugins() {
            return Files.readString(Harness.fixture(FIXTURE + "plugins.xml")).lines()
                .map(line -> line.isEmpty() ? line : "    " + line).collect(Collectors.joining("\n")).stripTrailing();
        }

        // Written rather than copied, so the restored source is newer than the class an earlier invocation compiled, as
        // the shell suite's cp left it.
        @SneakyThrows
        private static Consumer restored() {
            return CONSUMER.write(INTEGRATION_TEST, Files.readString(Harness.fixture(FIXTURE + "DecisionIT.java")));
        }

        private static String enabledAgain(String test) {
            String failing = ConsumerSteps.replaceFirst(test, FIRST_ASSERTION, FAILING_ASSERTION);
            String enabled = ConsumerSteps.replaceFirst(failing, "value(false)", "value(true)");
            return ConsumerSteps.replaceFirst(enabled, "coversTheDisabledOutcome", "coversTheEnabledOutcomeAgain");
        }
    }
}

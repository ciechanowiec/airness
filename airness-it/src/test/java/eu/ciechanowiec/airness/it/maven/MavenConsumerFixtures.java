package eu.ciechanowiec.airness.it.maven;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import lombok.experimental.UtilityClass;

/**
 * The plain consumer whose profile requests are judged at validate and which then verifies whole, each build run once,
 * in this order, when the first test reaches one.
 */
@UtilityClass
final class MavenConsumerFixtures {

    private static final String VALIDATE = "validate";
    private static final String SKIP_TESTS = "-DskipTests";
    private static final String REPORT_ONLY = "-Dairness.enforce=false";
    private static final String TESTS = "src/test/java/org/sample/";

    // The consumer's own test reads the Git configuration its parent names, the one assets-sync placed in the
    // consumer, rather than the one this suite exports for its own git or the machine's.
    private static final String GIT_CONFIGURATION_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import java.nio.file.Path;
        import org.junit.jupiter.api.Test;

        class GitConfigurationTest {

            @Test
            void readsTheManagedGitConfiguration() {
                assertEquals(
                    Path.of(".airness/test.gitconfig").toAbsolutePath().toString(), System.getenv("GIT_CONFIG_GLOBAL")
                );
            }
        }
        """;

    // The typography check refuses the narrow no-break space raw, so a test that expects one writes its escape,
    // which Checkstyle admits.
    private static final String GROUPING_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import java.text.NumberFormat;
        import java.util.Locale;
        import org.junit.jupiter.api.Test;

        class GroupingTest {

            private static final int POPULATION = 1_234_567;

            @Test
            void groupsFrenchDigitsWithANarrowNoBreakSpace() {
                assertEquals("1\\u202F234\\u202F567", NumberFormat.getIntegerInstance(Locale.FRANCE)\
        .format(POPULATION));
            }
        }
        """;

    /**
     * The consumer.
     *
     * @return the consumer, after every build
     */
    static Consumer consumer() {
        return Run.CONSUMER;
    }

    /**
     * The validation with the Extended profile.
     *
     * @return the finished build
     */
    static Execution extendedProfile() {
        return Run.EXTENDED;
    }

    /**
     * The validation with the Extended profile, offline.
     *
     * @return the finished build
     */
    static Execution extendedOffline() {
        return Run.OFFLINE;
    }

    /**
     * The validation with the format profile deactivated.
     *
     * @return the finished build
     */
    static Execution formatDeactivated() {
        return Run.DEACTIVATED;
    }

    /**
     * The validation that activates a profile nobody declares.
     *
     * @return the finished build
     */
    static Execution missingActivation() {
        return Run.MISSING;
    }

    /**
     * The validation that deactivates a profile nobody declares.
     *
     * @return the finished build
     */
    static Execution missingDeactivation() {
        return Run.MISSING_DEACTIVATION;
    }

    /**
     * The clean verification of the consumer with its two added tests.
     *
     * @return the finished build
     */
    static Execution lifecycle() {
        return Run.LIFECYCLE;
    }

    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("maven-consumer");
        private static final Execution EXTENDED = CONSUMER.maven(
            "profile_extended", VALIDATE, "-Pextended", SKIP_TESTS
        );
        private static final Execution OFFLINE = CONSUMER.maven(
            "profile_extended_offline", VALIDATE, "-Pextended", "-o"
        );
        private static final Execution DEACTIVATED = CONSUMER.maven(
            "profile_deactivated", VALIDATE, "-P!format", SKIP_TESTS
        );
        private static final Execution MISSING = CONSUMER.maven(
            "profile_missing", VALIDATE, "-Pmissing-profile", SKIP_TESTS, REPORT_ONLY
        );
        private static final Execution MISSING_DEACTIVATION = CONSUMER.maven(
            "profile_missing_deactivation", VALIDATE, "-P!missing-profile", SKIP_TESTS, REPORT_ONLY
        );
        private static final Execution LIFECYCLE = CONSUMER
            .write(TESTS + "GitConfigurationTest.java", GIT_CONFIGURATION_TEST)
            .write(TESTS + "GroupingTest.java", GROUPING_TEST)
            .maven("lifecycle_clean", "clean", "verify");
    }
}

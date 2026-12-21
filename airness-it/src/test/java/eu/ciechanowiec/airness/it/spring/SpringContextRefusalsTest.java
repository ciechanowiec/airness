package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.nio.file.Files;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringContextRefusalsTest {

    private static final String TEST = "src/test/java/org/sample/";
    private static final String RESOURCES = "src/main/resources/";
    private static final String CLEAN = "clean";
    private static final String CONTEXT = "airness:spring-context";

    private static final String NARROW_CONFIGURATION = """
        package org.sample;

        import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
        import org.springframework.boot.test.context.TestConfiguration;

        /**
         * A context deliberately narrower than the production application.
         */
        @EnableAutoConfiguration
        @TestConfiguration(proxyBeanMethods = false)
        public final class NarrowConfiguration {

            /**
             * Identifies this deliberately narrow configuration.
             *
             * @return the configuration identity
             */
            public String identity() {
                return "narrow";
            }
        }
        """;

    private static final String NARROW_CONTEXT_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertTrue;

        import org.junit.jupiter.api.Test;
        import org.springframework.boot.SpringApplication;
        import org.springframework.boot.WebApplicationType;
        import org.springframework.context.ConfigurableApplicationContext;

        class ContextTest {

            @Test
            void startsOnlyTheNarrowConfiguration() {
                SpringApplication application = new SpringApplication(NarrowConfiguration.class);
                application.setWebApplicationType(WebApplicationType.NONE);
                try (ConfigurableApplicationContext context = application.run()) {
                    assertTrue(context.isActive(), "the narrow context reached ready");
                }
            }
        }
        """;

    @Test
    void aReadyTestOnlyContextIsNotApplicationEvidence() {
        assertEquals(1, Run.NARROW.status(), Run.NARROW::toString);
    }

    @Test
    void narrowedEvidenceNamesTheMissingProductionSource() {
        assertTrue(
            Run.NARROW.matches("contains no current run that reached ready with this production application"),
            Run.NARROW::toString
        );
    }

    @Test
    void aReadyRunOnPlatformThreadsIsRefused() {
        assertEquals(1, Run.PLATFORM.status(), Run.PLATFORM::toString);
    }

    @Test
    void theRunOnPlatformThreadsIsReportedUnderItsOwnHeadline() {
        assertTrue(
            Run.PLATFORM.matches("Spring applications not running on virtual threads in a servlet context"),
            Run.PLATFORM::toString
        );
    }

    @Test
    void theRefusalNamesThePropertyThatRepairsIt() {
        assertTrue(Run.PLATFORM.matches("spring[.]threads[.]virtual[.]enabled=true"), Run.PLATFORM::toString);
    }

    @Test
    void aProfileTurningVirtualThreadsOffIsRefused() {
        assertEquals(1, Run.PLATFORM_PROFILE.status(), Run.PLATFORM_PROFILE::toString);
    }

    @Test
    void theProfileRefusalNamesTheFileAndTheKey() {
        assertTrue(
            Run.PLATFORM_PROFILE.matches("application-production[.]properties.*spring[.]threads[.]virtual[.]enabled"),
            Run.PLATFORM_PROFILE::toString
        );
    }

    /**
     * The builds every test reads, each of a copy of the spring consumer, run once, in order, when the first test
     * reaches them: a ready run whose source is a test-only configuration rather than the production application,
     * then a ready run on platform threads, then the same consumer with a profile turning virtual threads off where
     * no test runs.
     */
    private static final class Run {

        private static final Execution NARROW = SpringBuildFixtures.copy("spring-narrow")
            .write(TEST + "NarrowConfiguration.java", NARROW_CONFIGURATION)
            .write(TEST + "ContextTest.java", NARROW_CONTEXT_TEST)
            .maven("spring_narrow", CLEAN, "test", CONTEXT);
        private static final Consumer PLATFORM_CONSUMER = platformThreads();
        private static final Execution PLATFORM = PLATFORM_CONSUMER.maven("spring_platform", CLEAN, "test", CONTEXT);
        private static final Execution PLATFORM_PROFILE = PLATFORM_CONSUMER
            .write(RESOURCES + "application.properties", "spring.threads.virtual.enabled=true\n")
            .write(RESOURCES + "application-production.properties", "spring.threads.virtual.enabled=false\n")
            .maven("spring_platform_profile", "airness:spring-configuration");

        @SneakyThrows
        private static Consumer platformThreads() {
            Consumer platform = SpringBuildFixtures.copy("spring-platform");
            Files.delete(platform.directory().resolve(RESOURCES + "application.properties"));
            return platform;
        }
    }
}

package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.SpringFixtures;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class ServerErrorsTest {

    private static final String UNDECLARED = "undeclared";
    private static final String DECLARED = "declared";
    private static final String IDLE = "idle";
    private static final String REFUSE = "assertFalse";
    private static final String REFUSAL_CALL = "this.refusals.refuse(\"closed\"), \"a closed account is refused\"";
    private static final String IDLE_CALL
        = "Refusals.class, this.refusals.getClass(), \"the component is the one asked for\"";
    private static final String DECLARATION_IMPORT = "\nimport eu.ciechanowiec.airness.spring.ExpectedServerError;";
    private static final String DECLARATION
        = "\n    @ExpectedServerError(logger = Refusals.class, reason = \"the refusal is what the test drives\")";

    // The dependency the component's code names to report its refusals.
    private static final String LOGGING_API = """
            <dependencies>
                <dependency>
                    <groupId>org.slf4j</groupId>
                    <artifactId>slf4j-api</artifactId>
                    <scope>compile</scope>
                </dependency>
        """;

    private static final String REFUSALS_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.@ASSERTION@;
        @IMPORT@
        import org.junit.jupiter.api.Test;

        @ApplicationTest
        class RefusalsTest {

            private final Refusals refusals;

            RefusalsTest(Refusals refusals) {
                this.refusals = refusals;
            }

            @Test@DECLARATION@
            void refusesAClosedAccount() {
                @ASSERTION@(@CALL@);
            }
        }
        """;

    private static final String REFUSALS = """
        package org.sample;

        import org.slf4j.Logger;
        import org.slf4j.LoggerFactory;
        import org.springframework.stereotype.Component;

        /**
         * Refuses what the application cannot do, and reports each refusal.
         */
        @Component
        public final class Refusals {

            private static final Logger LOG = LoggerFactory.getLogger(Refusals.class);

            /**
             * Refuses one request.
             *
             * @param reason why it is refused
             * @return false, always
             */
            public boolean refuse(String reason) {
                LOG.error("refused: {}", reason);
                return false;
            }
        }
        """;

    @Test
    void anErrorTheTestDidNotDeclareFailsIt() {
        assertEquals(1, Run.UNDECLARED_RUN.status(), Run.UNDECLARED_RUN::toString);
    }

    @Test
    void theFailureNamesTheTestThatDidNotDeclareIt() {
        assertTrue(
            Run.UNDECLARED_RUN.matches("org.sample.RefusalsTest.refusesAClosedAccount did not declare"),
            Run.UNDECLARED_RUN::toString
        );
    }

    @Test
    void theFailureNamesTheLoggerAndWhatItReported() {
        assertTrue(Run.UNDECLARED_RUN.matches("org.sample.Refusals: refused: closed"), Run.UNDECLARED_RUN::toString);
    }

    @Test
    void aDeclaredErrorPassesAFullVerification() {
        assertEquals(0, Run.DECLARED_RUN.status(), Run.DECLARED_RUN::toString);
    }

    @Test
    void aDeclarationNothingProvokedFailsTheTest() {
        assertEquals(1, Run.IDLE_RUN.status(), Run.IDLE_RUN::toString);
    }

    @Test
    void theFailureNamesTheDeclarationNothingProvoked() {
        assertTrue(
            Run.IDLE_RUN.matches("refusesAClosedAccount declares server errors it never provoked"),
            Run.IDLE_RUN::toString
        );
    }

    /**
     * The builds every test reads, run once, when the first test reaches them: the Spring Boot consumer with a
     * component that logs at ERROR, the way an application reports a failure it has turned into an answer, copied
     * once for each test that drives it. The declared copy runs a whole lifecycle, so the declaration is proven to
     * pass every check a consumer meets, and not only the test phase.
     */
    private static final class Run {

        private static final Consumer APPLICATION = SpringFixtures.contextTest(
            SpringFixtures.application("server-errors-app", "server_errors_assets")
        ).edit(
            "pom.xml",
            pom -> pom.replaceFirst(Pattern.quote("    <dependencies>\n"), Matcher.quoteReplacement(LOGGING_API))
        ).write("src/main/java/org/sample/Refusals.java", REFUSALS)
            .commit("test(it): add a component that reports its refusals");
        private static final Execution UNDECLARED_RUN = driven(UNDECLARED).maven(
            "server_errors_undeclared", "clean", "test"
        );
        private static final Execution DECLARED_RUN = driven(DECLARED).maven(
            "server_errors_declared", "clean", "verify"
        );
        private static final Execution IDLE_RUN = driven(IDLE).maven("server_errors_idle", "clean", "test");

        private static Consumer driven(String variant) {
            return Consumer.empty("server-errors-" + variant).copyFrom(APPLICATION.directory(), ".")
                .write("src/test/java/org/sample/RefusalsTest.java", refusalsTest(variant))
                .commit("test(it): drive the refusal with the " + variant + " test");
        }

        // The test that drives the refusal: it provokes the error without declaring it (undeclared), declares the error
        // it provokes (declared), or declares it and provokes nothing (idle).
        private static String refusalsTest(String variant) {
            boolean declaring = !UNDECLARED.equals(variant);
            boolean idle = IDLE.equals(variant);
            String assertion = idle ? "assertEquals" : REFUSE;
            return REFUSALS_TEST.replace("@ASSERTION@", assertion)
                .replace("@IMPORT@", declaring ? DECLARATION_IMPORT : "")
                .replace("@DECLARATION@", declaring ? DECLARATION : "")
                .replace("@CALL@", idle ? IDLE_CALL : REFUSAL_CALL);
        }
    }
}

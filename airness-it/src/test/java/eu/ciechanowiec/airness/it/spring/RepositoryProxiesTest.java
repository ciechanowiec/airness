package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class RepositoryProxiesTest {

    // Exception translation is exercised only by the real-context tests, not by the application.
    private static final String SPRING_TX = """
                <dependency>
                    <groupId>org.springframework</groupId>
                    <artifactId>spring-tx</artifactId>
                    <scope>test</scope>
                </dependency>
            </dependencies>\
        """;

    private static final String CATALOGUE = """
        package org.sample;

        import org.springframework.stereotype.Repository;

        /**
         * A catalogue whose public lookup can be called through a Spring proxy.
         */
        @Repository
        public class Catalogue {

            /**
             * Reads a normalized catalogue key.
             *
             * @param key the requested key
             * @return the normalized key
             */
            public String lookup(String key) {
                return key.strip();
            }
        }
        """;

    @Test
    void aConcreteRepositoryVerifiesWithTheInstalledFinalityExemption() {
        assertEquals(0, Run.VERIFY.status(), Run.VERIFY::toString);
    }

    @Test
    void allRealRepositoryProxyControlsExecuteSuccessfully() {
        assertTrue(
            Run.VERIFY.matches("Tests run: 4, Failures: 0, Errors: 0, Skipped: 0.*RepositoryRuntimeTest"),
            Run.VERIFY::toString
        );
    }

    @Test
    void theRepositoryConsumerReachesTheFullVerificationVerdict() {
        assertTrue(Run.VERIFY.matches("BUILD SUCCESS"), Run.VERIFY::toString);
    }

    /**
     * The full verification of a copy of the spring consumer with a concrete repository and the tests that call it
     * through every kind of Spring proxy, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = SpringBuildFixtures.copy("repository-proxy-app")
            .edit("pom.xml", pom -> pom.replaceFirst("(?m)^ {4}</dependencies>", SPRING_TX))
            .write("src/main/java/org/sample/Catalogue.java", CATALOGUE)
            .copyFrom(
                Harness.fixture("spring/repository-proxies/RepositoryRuntimeTest.java"),
                "src/test/java/org/sample/RepositoryRuntimeTest.java"
            ).git("add", "--all");
        private static final Execution VERIFY = CONSUMER.maven("repository_proxy_verify", "clean", "verify");
    }
}

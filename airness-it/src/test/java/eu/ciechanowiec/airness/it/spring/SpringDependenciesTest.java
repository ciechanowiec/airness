package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringDependenciesTest {

    private static final String POM = "pom.xml";

    // The test starter's declaration, which the dependencies below are written after, so the list stays in the
    // order the recipe set sorts it into.
    private static final String TEST_STARTER = """
        <artifactId>spring-boot-starter-test</artifactId>
                    <scope>test</scope>
                </dependency>
        """;

    private static final String CLOUD_DEPENDENCY = """
                <dependency>
                    <groupId>org.springframework.cloud</groupId>
                    <artifactId>spring-cloud-starter-gateway-server-webmvc</artifactId>
                    <scope>compile</scope>
                </dependency>
        """;

    private static final String CLOUD_BOM = """
            <dependencyManagement>
                <dependencies>
                    <dependency>
                        <groupId>org.springframework.cloud</groupId>
                        <artifactId>spring-cloud-dependencies</artifactId>
                        <version>2025.1.5</version>
                        <type>pom</type>
                        <scope>import</scope>
                    </dependency>
                </dependencies>
            </dependencyManagement>

        """;

    private static final String DEPENDENCIES = "    <dependencies>\n";

    private static final String SESSION_DEPENDENCY = """
                <dependency>
                    <groupId>org.springframework.session</groupId>
                    <artifactId>spring-session-data-redis</artifactId>
                    <scope>compile</scope>
                </dependency>
        """;

    @Test
    void aSpringCloudStarterResolvesFromTheTrainTheParentImports() {
        assertEquals(0, Run.CLOUD_STARTER.status(), Run.CLOUD_STARTER::toString);
    }

    @Test
    void theDependencyAnalysisReportsNoUnusedDeclaration() {
        assertFalse(Run.CLOUD_STARTER.matches("Unused declared dependencies found"), Run.CLOUD_STARTER::toString);
    }

    @Test
    void aReleaseTrainTheProjectImportsItselfIsRefused() {
        assertEquals(1, Run.OWN_TRAIN.status(), Run.OWN_TRAIN::toString);
    }

    @Test
    void theRefusalNamesTheTrainTheParentOwns() {
        assertTrue(
            Run.OWN_TRAIN.matches(
                "Remove child declaration of org[.]springframework[.]cloud:spring-cloud-dependencies"
            ),
            Run.OWN_TRAIN::toString
        );
    }

    @Test
    void springSessionFromTheManagedPlatformPassesTheLicenseCheck() {
        assertEquals(0, Run.SESSION.status(), Run.SESSION::toString);
    }

    @Test
    void noSpringSessionArtifactReportsTheBroadcomMetadataLicense() {
        assertFalse(Run.SESSION.matches("Broadcom Foundation License"), Run.SESSION::toString);
    }

    /**
     * The builds every test reads, each of a copy of the spring consumer, run once, when the first test reaches them:
     * a Spring Cloud starter declared with a scope and no version, the same project importing the release train
     * itself, and the Redis store of Spring Session declared the same way.
     */
    private static final class Run {

        private static final Consumer CLOUD_STARTER_CONSUMER = SpringBuildFixtures.copy("spring-cloud-starter")
            .edit(POM, pom -> inserted(pom, CLOUD_DEPENDENCY)).git("add", "--all");
        private static final Execution CLOUD_STARTER = CLOUD_STARTER_CONSUMER.maven(
            "spring_cloud_starter", "clean", "test-compile", "dependency:analyze-only@airness-analyze-dependencies"
        );
        private static final Execution OWN_TRAIN = Consumer.empty("spring-cloud-own-train")
            .copyFrom(CLOUD_STARTER_CONSUMER.directory(), ".")
            .edit(POM, pom -> pom.replaceFirst(Pattern.quote(DEPENDENCIES), Matcher.quoteReplacement(CLOUD_BOM) + "$0"))
            .git("add", "--all").maven("spring_cloud_own_train", "validate");
        private static final Execution SESSION = SpringBuildFixtures.copy("spring-session")
            .edit(POM, pom -> inserted(pom, SESSION_DEPENDENCY)).git("add", "--all")
            .maven("spring_session", "airness:license-metadata", "license:add-third-party");

        private static String inserted(String pom, String declaration) {
            return pom.replaceFirst(Pattern.quote(TEST_STARTER), Matcher.quoteReplacement(TEST_STARTER + declaration));
        }
    }
}

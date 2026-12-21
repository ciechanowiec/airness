package eu.ciechanowiec.airness.it.maven;

import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.POM;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SETTINGS;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SKIP_TESTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.PomEdits;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * AssertJ is the project's to declare and the harness's to version: declared bare it passes, and its version is the
 * harness's, while a version the project writes is refused. A version that pins an artifact reads a property the
 * project declares itself: a literal is refused, and so is a property only the harness's own poms declare, while one
 * the project declares is accepted.
 */
@Tag("maven")
@ResourceLock("maven")
class ModelVersionPolicyTest {

    private static final String PROJECT_END = "</project>";
    private static final String TEXT_VERSION = "commons-text.version";

    // A JUnit Platform artifact declared bare takes the version of the JUnit release the harness pins.
    private static final String BARE_DEPENDENCIES = "<dependencies><dependency><groupId>org.assertj</groupId>"
        + "<artifactId>assertj-core</artifactId><scope>test</scope></dependency>"
        + "<dependency><groupId>org.junit.platform</groupId>"
        + "<artifactId>junit-platform-launcher</artifactId><scope>test</scope></dependency>"
        + "</dependencies>";

    @Test
    void assertjAndAJunitPlatformArtifactDeclaredWithoutAVersionPass() {
        assertEquals(0, Run.BARE.status(), Run.BARE::toString);
    }

    @Test
    void aBareAssertjResolvesAtTheHarnessVersion() {
        assertTrue(
            Run.BARE.matches("org[.]assertj:assertj-core:jar:" + pinned("assertj") + ":test"), Run.BARE::toString
        );
    }

    @Test
    void aBareJunitPlatformArtifactResolvesAtThePinnedJunitRelease() {
        assertTrue(
            Run.BARE.matches("org[.]junit[.]platform:junit-platform-launcher:jar:" + pinned("junit") + ":test"),
            Run.BARE::toString
        );
    }

    @Test
    void aProjectCannotChooseItsOwnAssertjVersion() {
        assertEquals(1, Run.ASSERTJ_VERSION.status(), Run.ASSERTJ_VERSION::toString);
    }

    @Test
    void theAssertjVersionIsIdentified() {
        assertTrue(
            Run.ASSERTJ_VERSION.matches(
                "Remove child <version> from org[.]assertj:assertj-core; Airness owns this version"
            ),
            Run.ASSERTJ_VERSION::toString
        );
    }

    @Test
    void aLiteralDependencyVersionIsRefused() {
        assertEquals(1, Run.LITERAL.status(), Run.LITERAL::toString);
    }

    @Test
    void theLiteralVersionIsNamedWithThePropertyToDeclare() {
        assertTrue(
            Run.LITERAL.matches(
                "<version>1[.]14[.]0</version> of org[.]apache[.]commons:commons-text"
                    + " with [$][{]commons-text[.]version[}]"
            ),
            Run.LITERAL::toString
        );
    }

    @Test
    void aVersionPropertyOnlyTheHarnessDeclaresIsRefused() {
        assertEquals(1, Run.BORROWED.status(), Run.BORROWED::toString);
    }

    @Test
    void theBorrowedPropertyIsNamedAsTheHarnesss() {
        assertTrue(
            Run.BORROWED.matches("Airness owns [$][{]airness[.]plugin[.]lang3[.]version[}]"), Run.BORROWED::toString
        );
    }

    @Test
    void aVersionPropertyTheProjectDeclaresIsAccepted() {
        assertEquals(0, Run.DECLARED.status(), Run.DECLARED::toString);
    }

    // The version the harness's own root project file pins for a library, as the shell suite read it with sed.
    @SneakyThrows
    private static String pinned(String library) {
        String root = Files.readString(Harness.repository().resolve("pom.xml"));
        String element = library + "[.]version>";
        Matcher pinned = Pattern.compile(".*<" + element + "(.*)</" + element + ".*").matcher(root);
        return pinned.find() ? pinned.group(1) : "";
    }

    /**
     * The builds every test reads, each from the consumer's own project file, run once, when the first test reaches
     * them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = ModelPolicyFixtures.consumer();
        // Without the test skip, which would skip the dependency listing too and leave only the required checks.
        private static final Execution BARE = CONSUMER.write(POM, appended(BARE_DEPENDENCIES))
            .maven("model_assertj_bare", SETTINGS, "dependency:list");
        // The first scope follows AssertJ, so only AssertJ is given a version.
        private static final String VERSIONED = appended(
            ConsumerSteps.replaceFirst(
                BARE_DEPENDENCIES, "</artifactId><scope>test", "</artifactId><version>3.26.0</version><scope>test"
            )
        );
        private static final Execution ASSERTJ_VERSION = CONSUMER.write(POM, VERSIONED)
            .maven("model_assertj_version", SETTINGS, SKIP_TESTS);
        private static final String LITERAL_POM = ModelPolicyFixtures.literallyVersioned(
            ModelPolicyFixtures.original(), "1.14.0"
        );
        private static final Execution LITERAL = CONSUMER.write(POM, LITERAL_POM)
            .maven("model_literal_version", SETTINGS, SKIP_TESTS);
        private static final String BORROWED_POM = ModelPolicyFixtures.propertyVersioned(
            ModelPolicyFixtures.original(), "airness.plugin.lang3.version"
        );
        private static final Execution BORROWED = CONSUMER.write(POM, BORROWED_POM)
            .maven("model_borrowed_version", SETTINGS, SKIP_TESTS);
        private static final String DECLARED_POM = PomEdits.declareProperty(
            ModelPolicyFixtures.propertyVersioned(ModelPolicyFixtures.original(), TEXT_VERSION), TEXT_VERSION, "1.14.0"
        );
        private static final Execution DECLARED = CONSUMER.write(POM, DECLARED_POM)
            .maven("model_declared_version", SETTINGS, SKIP_TESTS);

        private static String appended(String block) {
            return ConsumerSteps.replaceFirst(ModelPolicyFixtures.original(), PROJECT_END, block + PROJECT_END);
        }
    }
}

package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Every {@code README.adoc} of a governed project is linted, by the rules the project's own settings hold.
 */
@Tag("maven")
@ResourceLock("maven")
class DocumentLintTest {

    private static final String PACKAGING = "$1    <packaging>pom</packaging>\n";
    private static final String MODULES = "\n    <modules>\n        <module>module</module>\n    </modules>\n$1";

    private static final String MODULE_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>org.sample</groupId>
                <artifactId>consumer</artifactId>
                <version>9.4.2</version>
            </parent>

            <artifactId>module</artifactId>
            <packaging>pom</packaging>
        </project>
        """;

    @Test
    void aDocumentWithoutSettingsFailsAndNamesTheGoalThatWritesThem() {
        assertAll(
            () -> assertEquals(1, Run.UNPREPARED.status(), Run.UNPREPARED::toString),
            () -> assertTrue(
                Run.UNPREPARED.matches("Run 'mvn eu[.]ciechanowiec:adocent-maven-plugin:[^ ]+:init'"),
                Run.UNPREPARED::toString
            )
        );
    }

    @Test
    void everyDocumentIsLintedOnceTheSettingsExist() {
        assertAll(
            () -> assertEquals(0, Run.PREPARED.status(), Run.PREPARED::toString),
            () -> assertTrue(Run.PREPARED.matches("No findings in README[.]adoc"), Run.PREPARED::toString),
            () -> assertTrue(Run.PREPARED.matches("No findings in docs/README[.]adoc"), Run.PREPARED::toString)
        );
    }

    @Test
    void anErrorFailsTheBuildAndIsOnlyReportedInReportOnlyMode() {
        assertAll(
            () -> assertEquals(1, Run.FAULTY.status(), Run.FAULTY::toString),
            () -> assertTrue(
                Run.FAULTY.matches("adocent found errors in docs/README[.]adoc"), Run.FAULTY::toString
            ),
            () -> assertEquals(0, Run.REPORTED.status(), Run.REPORTED::toString),
            () -> assertTrue(
                Run.REPORTED.matches("adocent found errors in docs/README[.]adoc"), Run.REPORTED::toString
            )
        );
    }

    @Test
    void aBuildThatSkipsItsTestsSkipsTheLint() {
        assertAll(
            () -> assertEquals(0, Run.SKIPPED.status(), Run.SKIPPED::toString),
            () -> assertTrue(Run.SKIPPED.matches("The lint of adocent is skipped"), Run.SKIPPED::toString)
        );
    }

    @Test
    void theRootLintsTheDocumentOfAModuleAndTheModuleDoesNot() {
        assertAll(
            () -> assertEquals(0, Run.REACTOR.status(), Run.REACTOR::toString),
            () -> assertTrue(Run.REACTOR.matches("No findings in module/README[.]adoc"), Run.REACTOR::toString),
            () -> assertTrue(
                Run.REACTOR.matches("adocent has no document to lint in this module"), Run.REACTOR::toString
            ),
            () -> assertFalse(Run.REACTOR.matches("No findings in README[.]adoc"), Run.REACTOR::toString)
        );
    }

    /**
     * The builds every test reads, run once, in the order they are written, when the first test reaches one.
     */
    private static final class Run {

        private static final String README = "README.adoc";
        private static final String NESTED = "docs/README.adoc";
        private static final String PHASE = "process-test-classes";
        private static final Consumer CONSUMER = Consumer.copy("document-lint").write(README, "= Sample\n");
        private static final Execution UNPREPARED = CONSUMER.maven("documents_unprepared", PHASE);
        private static final Execution PREPARED = prepared().maven("documents_prepared", PHASE);
        private static final Execution FAULTY = CONSUMER
            .edit(NESTED, document -> document + "\nSee xref:#absent[the absent section].\n")
            .maven("documents_faulty", PHASE);
        private static final Execution REPORTED = CONSUMER
            .maven("documents_reported", PHASE, "-Dairness.enforce=false");
        private static final Execution SKIPPED = CONSUMER.maven("documents_skipped", PHASE, "-DskipTests");
        private static final Execution REACTOR = reactor().maven("documents_reactor", PHASE);

        // The goal writes the starter document only where none is, so the first one makes way for it.
        private static Consumer prepared() {
            CONSUMER.delete(README).prepare("documents_init", "adocent:init");
            return CONSUMER.write(NESTED, CONSUMER.read(README).orElseThrow());
        }

        // The only document lies in the module, so a lint the module ran for itself would name it without its path.
        private static Consumer reactor() {
            return Consumer.copy("document-lint-reactor").delete("src").edit(
                "pom.xml", pom -> pom.replaceFirst("(<version>9[.]4[.]2</version>\n)", PACKAGING)
                    .replaceFirst("(\n {4}<scm>)", MODULES)
            ).write("module/pom.xml", MODULE_POM).prepare("documents_reactor_init", "adocent:init")
                .move(README, "module/README.adoc");
        }
    }
}

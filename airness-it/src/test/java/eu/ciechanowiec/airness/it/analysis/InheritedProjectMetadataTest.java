package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerTemplate;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A module that inherits an Airness parent directly never passes through the root, so its metadata would come from
// Airness unless it declares its own, and below the root it is named after its directory.
@Tag("analysis")
@ResourceLock("analysis")
class InheritedProjectMetadataTest {

    @Test
    void aModuleOnAnAirnessParentInheritsNoAirnessLicense() {
        assertTrue(Run.REACTOR.matches("<licenses> comes from eu[.]ciechanowiec:airness"), Run.REACTOR::toString);
    }

    @Test
    void aModuleIsNamedAfterItsDirectory() {
        assertTrue(Run.REACTOR.matches("artifactId api-module differs from its directory api"), Run.REACTOR::toString);
    }

    @Test
    void aModuleOfTheProjectsRootPublishesTheAddressesTheRootStates() {
        assertFalse(Run.REACTOR.matches("https://git[.]example[.]invalid/consumer/web"), Run.REACTOR::toString);
    }

    @Test
    void aRootThatLetsMavenAppendTheModuleNameIsRefused() {
        assertTrue(
            Run.APPENDED.matches(
                "^ *(?:.ERROR. *|.WARNING. *)?url https://git[.]example[.]invalid/consumer/web is"
                    + " https://git[.]example[.]invalid/consumer in org[.]sample:consumer$"
            ), Run.APPENDED::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final String INHERITING = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>

                <parent>
                    <groupId>org.sample</groupId>
                    <artifactId>consumer</artifactId>
                    <version>9.4.2</version>
                </parent>

                <artifactId>web</artifactId>
                <packaging>pom</packaging>

                <name>web</name>
                <description>A module that inherits every address of the reactor root.</description>
            </project>
            """;

        private static final Consumer CONSUMER = reactor();
        private static final Execution REACTOR = CONSUMER.maven(
            "metadata_reactor", "validate", "-Dairness.enforce=false"
        );

        private static final Execution APPENDED = CONSUMER.edit(
            "pom.xml", pom -> pom.replaceFirst(
                "<project ", "<project child.project.url.inherit.append.path=\"true\" "
            )
        ).maven("metadata_appended", "validate", "-Dairness.enforce=false");

        // The module is a copy of the template consumer without its repository, moved under the reactor, whose
        // own sources go.
        @SneakyThrows
        private static Consumer reactor() {
            Consumer reactor = Consumer.copy("metadata-reactor").copyFrom(ConsumerTemplate.directory(), "api");
            Harness.delete(reactor.directory().resolve("api/.git"));
            Harness.delete(reactor.directory().resolve("src"));
            return reactor.write("web/pom.xml", INHERITING).edit("pom.xml", Run::aggregating).edit(
                "api/pom.xml", Run::undescribed
            );
        }

        private static String aggregating(String pom) {
            return pom.replaceFirst("( {4}<version>9[.]4[.]2</version>\n)", "$1    <packaging>pom</packaging>\n")
                .replaceFirst(
                    "(\n {4}<scm>)",
                    "\n    <modules>\n        <module>api</module>\n        <module>web</module>\n    </modules>\n$1"
                );
        }

        private static String undescribed(String pom) {
            return pom.replaceFirst("<artifactId>consumer</artifactId>", "<artifactId>api-module</artifactId>")
                .replaceFirst("(?s)\n {4}<name>.*?</scm>\n", "");
        }
    }
}

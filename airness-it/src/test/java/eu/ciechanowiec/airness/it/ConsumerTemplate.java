package eu.ciechanowiec.airness.it;

import java.nio.file.Path;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The consumer every case copies: a project that inherits the Java parent of the harness under test, carries one
 * class and its test, and is committed in a repository of its own, made once per run.
 */
@UtilityClass
public final class ConsumerTemplate {

    private static final Path DIRECTORY = create();

    private static final String POM = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-java</artifactId>
                <version>@AIRNESS_VERSION@</version>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>consumer</artifactId>
            <version>9.4.2</version>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;

    private static final String INSTRUCTIONS = """
        # Consumer instructions

        Run the Maven verification before committing a change.
        """;

    private static final String PACKAGE = """
        /**
         * Isolated consumer types used to exercise the inherited harness.
         */
        @NullMarked
        package org.sample;

        import org.jspecify.annotations.NullMarked;
        """;

    private static final String EXAMPLE = """
        package org.sample;

        /**
         * A small consumer fixture.
         */
        public final class Example {

            /**
             * Supplies a stable value.
             *
             * @return the value
             */
            public int value() {
                return 1;
            }
        }
        """;

    private static final String EXAMPLE_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class ExampleTest {

            @Test
            void readsTheProductionValue() {
                assertEquals(1, new Example().value());
            }
        }
        """;

    private static final String COMMIT_SUBJECT = "test(it): create an isolated consumer fixture";

    private static final String COMMIT_BODY
        = "The fixture proves installed parent inheritance before boundary-specific copies change it.";

    // Written once per run and copied for every case. The managed files are synchronized and the sources
    // formatted before the first commit, so a case starts from a project the harness has nothing to say about.
    @SneakyThrows
    private static Path create() {
        Consumer template = Consumer.empty(".consumer-template")
            .write("pom.xml", PomEdits.ownMetadata(POM, "consumer"))
            .write("AGENTS.md", INSTRUCTIONS)
            .write("src/main/java/org/sample/package-info.java", PACKAGE)
            .write("src/main/java/org/sample/Example.java", EXAMPLE)
            .write("src/test/java/org/sample/ExampleTest.java", EXAMPLE_TEST);
        template.initialize();
        template.prepare("setup_assets", "--quiet", "airness:assets-sync");
        template.prepare("setup_format", "--quiet", "process-resources", "-Pformat", "-Dairness.enforce=false");
        Harness.delete(template.directory().resolve("target"));
        template.commit(COMMIT_SUBJECT, COMMIT_BODY);
        return template.directory();
    }

    /**
     * The template's directory, made on first use.
     *
     * @return the directory
     */
    public static Path directory() {
        return DIRECTORY;
    }
}

package eu.ciechanowiec.airness.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * An isolated consumer project: a copy of the consumer template in the run's scratch directory, which inherits the
 * Java parent of the harness under test, carries one class and its test, and is committed in a repository of its own.
 */
final class Consumer {

    private final Path directory;

    private Consumer(Path directory) {
        this.directory = directory;
    }

    /**
     * A fresh copy of the consumer template.
     *
     * @param name the name of its directory, unique within the run
     * @return the copy
     */
    @SneakyThrows
    static Consumer copy(String name) {
        Path target = Harness.scratch().resolve(name);
        Path template = Template.DIRECTORY;
        try (Stream<Path> paths = Files.walk(template)) {
            for (Path source : paths.toList()) {
                Path copied = target.resolve(template.relativize(source).toString());
                Files.copy(source, copied, StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
        return new Consumer(target);
    }

    /**
     * Its root directory.
     *
     * @return the directory
     */
    Path directory() {
        return this.directory;
    }

    /**
     * Writes a file of the project, with any directory it needs.
     *
     * @param relative the file, relative to the project root
     * @param content  its text
     * @return this project
     */
    @SneakyThrows
    Consumer write(String relative, String content) {
        Path file = this.directory.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return this;
    }

    /**
     * Builds the project with Maven, reading the harness this build installed.
     *
     * @param id        the name the execution's log is written under, unique within the run
     * @param arguments the goals, phases and options of the build
     * @return the finished build
     */
    Execution maven(String id, String... arguments) {
        List<String> command = Stream.concat(
            Stream.of("mvn", "--batch-mode", "--no-transfer-progress"), Stream.of(arguments)
        ).toList();
        return Execution.run(id, this.directory, Map.of("MAVEN_ARGS", Harness.mavenArguments()), command);
    }

    private static final class Template {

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

                <name>consumer</name>
                <description>The consumer fixture of the Airness integration suite.</description>
                <url>https://git.example.invalid/consumer</url>
                <inceptionYear>2026</inceptionYear>

                <licenses>
                    <license>
                        <name>LicenseRef-Proprietary</name>
                    </license>
                </licenses>

                <developers>
                    <developer>
                        <name>Sample Organization</name>
                    </developer>
                </developers>

                <scm>
                    <connection>scm:git:https://git.example.invalid/consumer.git</connection>
                    <developerConnection>scm:git:https://git.example.invalid/consumer.git</developerConnection>
                    <url>https://git.example.invalid/consumer</url>
                </scm>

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
            Consumer template = new Consumer(Harness.scratch().resolve(".consumer-template"))
                .write("pom.xml", POM.replace("@AIRNESS_VERSION@", Harness.version()))
                .write("AGENTS.md", INSTRUCTIONS)
                .write("src/main/java/org/sample/package-info.java", PACKAGE)
                .write("src/main/java/org/sample/Example.java", EXAMPLE)
                .write("src/test/java/org/sample/ExampleTest.java", EXAMPLE_TEST);
            Path directory = template.directory();
            Execution.require("setup_git", directory, List.of("git", "init", "--quiet"));
            Execution.require("setup_git_name", directory, List.of("git", "config", "user.name", "Fixture"));
            Execution.require(
                "setup_git_email", directory, List.of("git", "config", "user.email", "fixture@example.invalid")
            );
            require(template.maven("setup_assets", "--quiet", "airness:assets-sync"));
            require(
                template.maven("setup_format", "--quiet", "process-resources", "-Pformat", "-Dairness.enforce=false")
            );
            Harness.delete(directory.resolve("target"));
            Execution.require("setup_git_add", directory, List.of("git", "add", "--all"));
            Execution.require(
                "setup_git_commit", directory,
                List.of("git", "commit", "--quiet", "--message", COMMIT_SUBJECT, "--message", COMMIT_BODY)
            );
            return directory;
        }

        private static void require(Execution execution) throws IOException {
            if (execution.status() != 0) {
                throw new IOException("setup of the consumer template failed" + System.lineSeparator() + execution);
            }
        }
    }
}

package eu.ciechanowiec.airness.maven.java;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every JAR a module attaches ships, and only the sources and Javadoc archives hold no code to judge.
 */
class AttachedArchivesTest {

    private static final String JAR = "jar";

    @TempDir
    private Path directory;

    @Test
    void readsEveryAttachedJarButTheDocumentation() {
        Artifact absent = this.attached(JAR, "absent", "absent.jar");
        absent.setFile(this.directory.resolve("nowhere.jar").toFile());
        List<Artifact> attached = Stream.concat(
            Stream.of("sources", "javadoc", "test-sources", "test-javadoc", "all", "tests")
                .map(classifier -> this.attached(JAR, classifier, classifier + ".jar")),
            Stream.of(
                this.attached("test-jar", "checks", "checks.jar"), this.attached("json", "cyclonedx", "bom.json"),
                absent
            )
        ).toList();
        assertEquals(
            List.of(
                new AttachedArchives.Archive(this.directory.resolve("all.jar"), false),
                new AttachedArchives.Archive(this.directory.resolve("tests.jar"), true),
                new AttachedArchives.Archive(this.directory.resolve("checks.jar"), true)
            ), AttachedArchives.of(attached)
        );
    }

    @SneakyThrows
    private Artifact attached(String type, String classifier, String file) {
        Artifact artifact = new DefaultArtifact(
            "com.example", "product", "1.0.0", "runtime", type, classifier, new DefaultArtifactHandler(type)
        );
        artifact.setFile(Files.writeString(this.directory.resolve(file), "archive").toFile());
        return artifact;
    }
}

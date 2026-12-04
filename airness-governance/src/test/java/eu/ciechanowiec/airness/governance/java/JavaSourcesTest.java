package eu.ciechanowiec.airness.governance.java;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaSourcesTest {

    @Test
    @SneakyThrows
    void readsTheSourcesOfARootMavenNamesThroughALinkedDirectory(@TempDir Path links) {
        Path root = new GitFixture("java-sources-linked").write("module/src/main/java/A.java", "class A {}\n")
            .write("module/README.md", "Readme.\n").root();
        Path linked = Files.createSymbolicLink(links.resolve("linked"), root);

        assertEquals(
            List.of(root.resolve("module/src/main/java/A.java")),
            JavaSources.under(root, List.of(linked.resolve("module/src/main/java"))),
            "a check that read nothing here would refuse the module for having no Java sources"
        );
    }
}

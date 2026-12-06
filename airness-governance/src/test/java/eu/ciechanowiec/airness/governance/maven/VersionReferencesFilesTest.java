package eu.ciechanowiec.airness.governance.maven;

import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.VERSION;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.antrun;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.build;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.dependencies;
import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VersionReferencesFilesTest {

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void declaresTheNamesOfEveryPropertyBlock() {
        Path pom = Files.writeString(
            this.directory.resolve("pom.xml"), """
                <project>
                    <properties><a.version>1</a.version><b>2</b></properties>
                    <profiles><profile><id>p</id><properties><c.version>3</c.version></properties></profile></profiles>
                    <build><plugins><plugin><configuration><properties><d.version>4</d.version></properties>
                    </configuration></plugin></plugins></build>
                </project>
                """
        );
        assertEquals(Set.of("a.version", "b", "c.version"), VersionReferences.declaredProperties(pom));
    }

    @Test
    @SneakyThrows
    void ordersTheProblemsOfAFileByTheirMessage() {
        Path pom = Files.writeString(
            this.directory.resolve("pom.xml"), "<project>" + build("<plugins>" + antrun() + "</plugins>")
                + dependencies(VERSION) + "</project>"
        );
        List<String> problems = VersionReferences.problems(pom, Set.of());
        assertEquals(problems.stream().sorted().toList(), problems);
        assertEquals(2, problems.size());
    }

    // Each module reads the properties it declares and those of the root pom it inherits.
    @Test
    void repositoryPomsVersionEveryArtifactFromAProperty() {
        Path root = repository();
        Set<String> inherited = VersionReferences.declaredProperties(root.resolve("pom.xml"));
        List<String> findings = Repository.trackedFiles(root).stream()
            .filter(VersionReferencesFilesTest::projectFile)
            .flatMap(
                path -> VersionReferences.problems(path, union(inherited, VersionReferences.declaredProperties(path)))
                    .stream()
                    .map(problem -> root.relativize(path) + ": " + problem)
            ).sorted()
            .toList();
        assertEquals(List.of(), findings);
    }

    private static boolean projectFile(Path path) {
        String name = path.getFileName().toString();
        boolean pom = "pom.xml".equals(name);
        boolean starter = "pom.xml.fixture".equals(name) && path.toString().contains("airness-starters");
        return pom || starter;
    }

    private static Set<String> union(Set<String> first, Set<String> second) {
        return Stream.concat(first.stream(), second.stream()).collect(Collectors.toUnmodifiableSet());
    }

    private static Path repository() {
        Path current = Path.of("").toAbsolutePath();
        return Stream.of(current, current.getParent())
            .filter(path -> Files.exists(path.resolve("airness-parent/pom.xml")))
            .findFirst()
            .orElseThrow();
    }
}

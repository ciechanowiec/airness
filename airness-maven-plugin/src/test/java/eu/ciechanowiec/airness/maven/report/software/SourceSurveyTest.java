package eu.ciechanowiec.airness.maven.report.software;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.software.SoftwareSource;
import eu.ciechanowiec.airness.governance.software.SourceArea;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceSurveyTest {

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void countsTheLinesOfEveryFileUnderItsType() {
        Path root = this.directory.toRealPath();
        Map<String, String> files = Map.of(
            "src/main/java/App.java", "class App {\n\n}\n", "src/test/java/AppTest.java", "class AppTest {\n}\n",
            "web/src/page.spec.ts", "one\n", "web/src/types.gen.ts", "one\ntwo\nthree\n", "pnpm-lock.yaml", "one\n",
            "install.sh", "one\n", "README.adoc", "one\n \ntwo\n", ".github/workflows/verify.yml", "on: push\n",
            ".devcontainer/Dockerfile", "FROM scratch\n", "infra/main.tf", "resource \"a\" \"b\" {}\n"
        );
        for (Map.Entry<String, String> file : files.entrySet()) {
            Files.createDirectories(root.resolve(file.getKey()).getParent());
            Files.writeString(root.resolve(file.getKey()), file.getValue());
        }
        Files.write(root.resolve("picture.png"), new byte[] {0, 1, 2, 0});
        Files.createDirectories(root.resolve("target"));
        Files.writeString(root.resolve("target/built.sh"), "one\n");
        Files.writeString(root.resolve(".gitignore"), "target/\n");
        git(root, "init", "--quiet");
        git(root, Stream.concat(Stream.of("add", "picture.png"), files.keySet().stream()).toArray(String[]::new));
        SoftwareSource source = SourceSurvey.of(root, List.of("web/src/*.gen.ts")).read("0a1b", true);
        assertEquals(files.size() + 2, source.files());
        assertEquals(
            Map.of(
                SourceArea.APPLICATION, 2, SourceArea.TESTS, 3, SourceArea.GENERATED, 4, SourceArea.SCRIPTS, 1,
                SourceArea.DOCUMENTATION, 2, SourceArea.CONFIGURATION, 4
            ), source.lines()
        );
        assertEquals(
            List.of("the development environment", "build pipelines", "infrastructure"), source.configured(),
            "the container of the development environment is no image of the project"
        );
    }

    @Test
    @SneakyThrows
    void namesWhatEveryFileCheckovReadsConfigures() {
        Path root = this.directory.toRealPath();
        git(root, "init", "--quiet");
        Files.writeString(root.resolve("settings.yaml"), "color: blue\n");
        assertEquals(List.of(), SourceSurvey.of(root, List.of()).read("0a1b", false).configured());
        Files.writeString(root.resolve("deploy.yaml"), "apiVersion: v1\nkind: Service\n");
        Files.writeString(root.resolve(".gitlab-ci.yml"), "test:\n  script: make\n");
        Files.writeString(root.resolve("web.Dockerfile"), "FROM scratch\n");
        assertEquals(
            List.of("container images", "build pipelines", "infrastructure"),
            SourceSurvey.of(root, List.of()).read("0a1b", false).configured()
        );
    }

    @SneakyThrows
    private static void git(Path root, String... arguments) {
        List<String> command = Stream.concat(Stream.of("git", "-C", root.toString()), Stream.of(arguments))
            .collect(Collectors.toList());
        assertEquals(0, new ProcessBuilder(command).inheritIO().start().waitFor());
    }
}

package eu.ciechanowiec.airness.maven.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.ContainerTools;
import eu.ciechanowiec.airness.maven.FixtureGit;
import eu.ciechanowiec.airness.maven.NpmFixture;
import eu.ciechanowiec.airness.maven.scanner.HostDocker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.SessionData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The images a module ships from the Dockerfiles in its own base directory are built, listed by the pinned scanner
 * where the compliance report reads every image's list, and removed, and a deeper Dockerfile or a base directory a
 * node project owns is left alone.
 */
class ModuleImagesTest {

    private static final String SCANNER = "aquasec/trivy:0.76.2@sha256:" + "a".repeat(64);
    private static final String LISTED = "{\"bomFormat\": \"CycloneDX\", \"components\": []}";
    private static final String DOCKERFILE = "Dockerfile";
    private static final String BROKEN = "broken.Dockerfile";
    private static final String FROM = "FROM eclipse-temurin:25-jre-alpine\n";
    private static final String RESULTS = "target/" + ImageSource.MODULE_RESULTS;

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void namesEveryDockerfileOfTheBaseDirectoryAndNoDeeperOne() {
        MavenProject project = this.module();
        for (String name : List.of(DOCKERFILE, "Dockerfile.debug", "api.Dockerfile", "fixtures/Dockerfile")) {
            Files.createDirectories(this.directory.resolve(name).getParent());
            Files.writeString(this.directory.resolve(name), FROM);
        }

        assertEquals(
            List.of(DOCKERFILE, "Dockerfile.debug", "api.Dockerfile"),
            ModuleImages.dockerfiles(project).stream().map(file -> String.valueOf(file.getFileName())).toList(),
            "every spelling of a Dockerfile's name in the base directory counts, and a fixture deeper does not"
        );
    }

    @Test
    @SneakyThrows
    void leavesABaseDirectoryThatIsANodeProjectToItsImageGate() {
        MavenProject project = this.module();
        project.getProperties().setProperty("airness.node.projects", ".");
        Files.writeString(this.directory.resolve("package.json"), "{\"name\": \"shop\", \"version\": \"1.0.0\"}\n");
        Files.writeString(this.directory.resolve(DOCKERFILE), FROM);

        assertEquals(List.of(), ModuleImages.dockerfiles(project));
    }

    @Test
    @SneakyThrows
    void listsTheImageOfEveryDockerfileWhereTheReportReadsItAndRemovesTheImage() {
        MavenProject project = this.module();
        Files.writeString(this.directory.resolve(DOCKERFILE), FROM);
        Recording docker = new Recording(Optional.empty());

        List<String> problems = new ModuleImages(new DockerImages(SCANNER, docker)).list(project);

        List<ImageEvidence> images = ImageEvidence.of(ImageSource.of(project)).orElseThrow();
        List<String> build = docker.commands().getFirst();
        String tag = build.get(build.indexOf("--tag") + 1);
        assertAll(
            () -> assertEquals(List.of(), problems),
            () -> assertEquals(1, images.size()),
            () -> assertEquals(DOCKERFILE, images.getFirst().dockerfile()),
            () -> assertEquals(this.directory.resolve(DOCKERFILE), images.getFirst().file()),
            () -> assertEquals("CycloneDX", images.getFirst().sbom().path("bomFormat").asText()),
            () -> assertEquals(
                List.of(
                    "docker", "build", "--quiet", "--file", this.directory.resolve(DOCKERFILE).toString(), "--tag",
                    tag, this.directory.toString()
                ),
                build,
                "the base directory is the build context"
            ),
            () -> assertTrue(tag.startsWith("airness-image-") && tag.endsWith(":verification"), tag),
            () -> assertTrue(docker.asked().contains("docker image rm --force " + tag), docker.asked()::toString)
        );
    }

    @Test
    @SneakyThrows
    void reportsADockerfileWhoseImageCannotBeBuiltAndListsTheOthers() {
        MavenProject project = this.module();
        Files.writeString(this.directory.resolve(DOCKERFILE), FROM);
        Files.writeString(this.directory.resolve(BROKEN), "FROM missing\n");
        Recording docker = new Recording(Optional.of(BROKEN));

        List<String> problems = new ModuleImages(new DockerImages(SCANNER, docker)).list(project);

        assertAll(
            () -> assertEquals(1, problems.size(), problems::toString),
            () -> assertTrue(
                problems.getFirst().startsWith(
                    project.getId() + ": " + BROKEN + ": the image could not be built and listed: docker build"
                ),
                problems.getFirst()
            ),
            () -> assertEquals(
                List.of(DOCKERFILE),
                ImageEvidence.of(ImageSource.of(project)).orElseThrow().stream().map(ImageEvidence::dockerfile)
                    .toList()
            ),
            () -> assertEquals(
                2L, docker.asked().stream().filter(command -> command.startsWith("docker image rm")).count(),
                "an image is removed whether or not its build completed"
            )
        );
    }

    @Test
    @SneakyThrows
    void clearsTheListsAnEarlierRunLeftAndWritesNoneForAModuleWithoutADockerfile() {
        MavenProject project = this.module();
        Path stale = Files.createDirectories(this.directory.resolve(RESULTS)).resolve("image-old.json");
        Files.writeString(stale, "{}");

        List<String> problems = new ModuleImages(new DockerImages(SCANNER, new Recording(Optional.empty())))
            .list(project);

        assertAll(
            () -> assertEquals(List.of(), problems),
            () -> assertFalse(Files.exists(stale), "a list an earlier run left cannot stand in for this run's"),
            () -> assertEquals(Optional.empty(), ImageEvidence.of(ImageSource.of(project)))
        );
    }

    @Test
    @SneakyThrows
    void recordsTheScannerAsAToolTheBuildRanOnlyWhenAModuleShipsAnImage() {
        MavenProject project = this.module();
        ModuleImages images = new ModuleImages(new DockerImages(SCANNER, new Recording(Optional.of(BROKEN))));
        SessionData data = new DefaultSessionData();
        boolean none = images.list(List.of(project), data).clean();
        List<String> before = ContainerTools.recorded(data);
        Files.writeString(this.directory.resolve(BROKEN), "FROM missing\n");
        Findings unlisted = images.list(List.of(project), data);
        assertAll(
            () -> assertTrue(none, "a module without a Dockerfile has no image to miss"),
            () -> assertEquals(List.of(), before),
            () -> assertEquals(List.of(SCANNER), ContainerTools.recorded(data)),
            () -> assertEquals(1, unlisted.offences().size(), unlisted::toString),
            () -> assertFalse(ImageEvidence.complete(ImageSource.of(project), true), "the failed listing is recorded")
        );
    }

    @Test
    @SneakyThrows
    void namesTheModuleWhoseListIsMissing() {
        MavenProject project = this.module();
        Path results = Files.createDirectories(this.directory.resolve(RESULTS));
        Files.writeString(results.resolve(ImageEvidence.RESULT), "{\"evidence\": [\"image-Dockerfile.json\"]}");

        IllegalStateException missing = assertThrows(
            IllegalStateException.class, () -> ImageEvidence.of(ImageSource.of(project))
        );
        assertTrue(
            Objects.requireNonNull(missing.getMessage()).startsWith(project.getId() + " module images:"),
            missing.getMessage()
        );
    }

    private MavenProject module() {
        FixtureGit.run(this.directory, "init", "--quiet");
        return NpmFixture.module(this.directory, false);
    }

    /**
     * Docker as a recording that builds every Dockerfile but a broken one, and lists every image it holds.
     */
    private static final class Recording implements HostDocker {

        private final Optional<String> broken;
        private final List<List<String>> commands;
        private final List<String> asked;

        Recording(Optional<String> broken) {
            this.broken = broken;
            this.commands = new ArrayList<>();
            this.asked = new ArrayList<>();
        }

        List<List<String>> commands() {
            return List.copyOf(this.commands);
        }

        List<String> asked() {
            return List.copyOf(this.asked);
        }

        @Override
        public String run(List<String> command, Optional<Path> input) {
            this.commands.add(command);
            boolean failing = command.contains("build") && this.broken.filter(
                name -> command.stream().anyMatch(argument -> argument.endsWith(name))
            ).isPresent();
            if (failing) {
                throw new IllegalStateException("docker build --quiet exited 1: pull access denied for missing");
            }
            return input.isPresent() ? LISTED : "";
        }

        @Override
        public boolean succeeds(List<String> command) {
            this.asked.add(String.join(" ", command));
            return true;
        }
    }
}

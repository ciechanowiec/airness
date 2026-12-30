package eu.ciechanowiec.airness.maven.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.scanner.HostDocker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * An image's packages are listed by the pinned scanner from a saved copy on its standard input, in a container with
 * no network and no mount, and a tag is pinned to the digest its registry names today.
 */
class DockerImagesTest {

    private static final String SCANNER = "aquasec/trivy:0.76.2@sha256:" + "a".repeat(64);
    private static final String BASE = "node:26.8.2-alpine@sha256:" + "b".repeat(64);
    private static final String DIGEST = "sha256:" + "c".repeat(64);
    private static final String EXPORT = "export";
    private static final String LISTED = "{\"bomFormat\": \"CycloneDX\", \"components\": []}";

    @Test
    void listsAnImageThisMachineHoldsWithoutPullingIt() {
        Recording docker = new Recording(true, command -> command.contains("run") ? LISTED : "");
        new DockerImages(SCANNER, docker).packages(BASE);
        List<String> run = docker.commands().stream().filter(command -> command.contains("run")).findFirst()
            .orElseThrow();
        assertAll(
            () -> assertEquals("docker image inspect " + BASE, docker.asked().getFirst()),
            () -> assertEquals("docker save --output", String.join(" ", docker.commands().getFirst().subList(0, 3))),
            () -> assertEquals(BASE, docker.commands().getFirst().getLast()),
            () -> assertTrue(
                run.containsAll(List.of("--network", "none", "--cap-drop=ALL", "--interactive", SCANNER)), run
                    .toString()
            ),
            () -> assertTrue(run.getLast().contains("--format cyclonedx --skip-files '**/*.jar'"), run.getLast()),
            () -> assertTrue(
                run.stream().noneMatch(argument -> argument.startsWith("--mount") || "-v".equals(argument))
            ),
            () -> assertTrue(
                docker.inputs().getFirst().endsWith("image.tar"),
                "the saved image reaches the scanner on its input"
            ),
            () -> assertFalse(
                docker.inputs().stream().map(Path::of).anyMatch(Files::exists),
                "the saved image is removed once listed"
            )
        );
    }

    @Test
    void readsTheFilesOfTheImageWithoutStartingItAndRunsEachRuntimeWithoutANetwork() {
        String node = "/usr/local/bin/node";
        Map<String, String> answers = Map.of(
            "docker create", "container-1\n", "--version", "v26.8.2\n", "#!/bin/sh", "runtime\tnode\t" + node + '\n'
        );
        Recording docker = new Recording(
            true, command -> answers.entrySet().stream()
                .filter(answer -> String.join(" ", command).contains(answer.getKey())).map(Map.Entry::getValue)
                .findFirst().orElse(LISTED)
        );
        JsonNode document = new DockerImages(SCANNER, docker).packages(BASE);
        List<String> commands = docker.commands().stream().map(command -> String.join(" ", command)).toList();
        List<String> version = docker.commands().getLast();
        assertAll(
            () -> assertEquals("pkg:generic/node@26.8.2", document.path("components").path(0).path("purl").asText()),
            () -> assertTrue(commands.contains("docker create " + BASE + " /airness"), commands::toString),
            () -> assertTrue(commands.stream().noneMatch(command -> command.startsWith("docker start"))),
            () -> assertTrue(docker.asked().contains("docker rm --force --volumes container-1")),
            () -> assertEquals(
                "docker rm --force --volumes " + version.get(version.indexOf("--name") + 1), docker.asked().getLast(),
                "the container is removed even when its run is given up"
            ),
            () -> assertTrue(
                version.containsAll(
                    List.of(
                        "--network", "none", "--cap-drop=ALL", "--read-only", "--memory", "--pids-limit",
                        "NODE_OPTIONS=", "_JAVA_OPTIONS=", "JAVA_TOOL_OPTIONS=",
                        "JDK_JAVA_OPTIONS="
                    )
                ), version::toString
            ),
            () -> assertEquals(
                List.of("--entrypoint", node, BASE, "--version"), version.subList(
                    version.size() - 4, version.size()
                )
            )
        );
    }

    @Test
    void removesTheContainerItCreatedWhenItsFilesCannotBeRead() {
        Recording docker = new Recording(
            true, command -> {
                if (command.contains(EXPORT)) {
                    throw new IllegalStateException("no space left on device");
                }
                return command.contains("run") ? LISTED : "container-2\n";
            }
        );
        assertThrows(IllegalStateException.class, () -> new DockerImages(SCANNER, docker).packages(BASE));
        assertTrue(docker.asked().contains("docker rm --force --volumes container-2"), docker.asked()::toString);
    }

    @Test
    void pullsAnImageThisMachineDoesNotHold() {
        Recording docker = new Recording(false, command -> command.contains("run") ? LISTED : "");
        new DockerImages(SCANNER, docker).packages(BASE);
        assertEquals(List.of("docker", "pull", "--quiet", BASE), docker.commands().getFirst());
    }

    @Test
    void refusesAListThatIsNoCycloneDxDocument() {
        Recording docker = new Recording(
            true, command -> command.contains("run") ? "{\"spdxVersion\": \"SPDX-2.3\"}" : ""
        );
        assertThrows(IllegalStateException.class, () -> new DockerImages(SCANNER, docker).packages(BASE));
    }

    @Test
    void pinsATagToTheDigestItsRegistryNamesToday() {
        Recording docker = new Recording(
            true, command -> command.contains("inspect") ? "[\"node@" + DIGEST + "\"]\n" : ""
        );
        assertAll(
            () -> assertEquals(
                "node:26.8.2-alpine@" + DIGEST, new DockerImages(SCANNER, docker).current("node:26.8.2-alpine")
            ),
            () -> assertEquals(List.of("docker", "pull", "--quiet", "node:26.8.2-alpine"), docker.commands().getFirst())
        );
    }

    @Test
    void failsForATagDockerRecordsNoDigestFor() {
        Recording docker = new Recording(true, command -> command.contains("inspect") ? "[]" : "");
        assertThrows(IllegalStateException.class, () -> new DockerImages(SCANNER, docker).current("kit:1.0.0"));
    }

    /**
     * Docker as a recording: whether an image is held, and what each command prints.
     */
    private static final class Recording implements HostDocker {

        private final boolean held;
        private final Function<List<String>, String> printed;
        private final List<List<String>> commands;
        private final List<String> asked;
        private final List<String> inputs;

        Recording(boolean held, Function<List<String>, String> printed) {
            this.held = held;
            this.printed = printed;
            this.commands = new ArrayList<>();
            this.asked = new ArrayList<>();
            this.inputs = new ArrayList<>();
        }

        List<List<String>> commands() {
            return List.copyOf(this.commands);
        }

        List<String> asked() {
            return List.copyOf(this.asked);
        }

        List<String> inputs() {
            return List.copyOf(this.inputs);
        }

        @Override
        public String run(List<String> command, Optional<Path> input) {
            this.commands.add(command);
            input.ifPresent(file -> this.inputs.add(file.toString()));
            return this.printed.apply(command);
        }

        @Override
        public boolean succeeds(List<String> command) {
            this.asked.add(String.join(" ", command));
            return this.held;
        }
    }
}

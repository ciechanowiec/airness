package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The check holds every tool a machine runs to its exact pinned release, the tools of the dev container there
 * alone, the Docker daemon in Extended verification alone, and a CI build to the dev container.
 */
class ToolchainCheckTest {

    private static final String JDK = "jdk";
    private static final String MAVEN = "maven";
    private static final String DOCKER = "docker";
    private static final String JDK_BUILD = "25.0.5.1+2";
    private static final String MAVEN_RELEASE = "3.10.2";
    private static final String DOCKER_RELEASE = "29.10.2";
    private static final String BROWSERS = "PLAYWRIGHT_BROWSERS_PATH";
    private static final Map<String, String> PINS = Map.of(
        "jdk.version", JDK_BUILD, "maven.version", MAVEN_RELEASE,
        "docker.version", DOCKER_RELEASE, "docker.scope", "devcontainer", "docker.minimum", "29.0.0",
        "ubuntu.version", "26.04.1", "ubuntu.scope", "image"
    );
    private static final Machine HOST = new Machine(false, false, false);
    private static final Machine CONTAINER = new Machine(false, true, false);

    @Test
    void passesAMachineThatRunsEveryPinnedRelease() {
        assertAll(
            () -> assertEquals(
                List.of(), problems(HOST, Map.of(JDK, JDK_BUILD, MAVEN, MAVEN_RELEASE), Optional.empty())
            ),
            () -> assertEquals(
                List.of(), problems(
                    CONTAINER, Map.of(JDK, JDK_BUILD, MAVEN, MAVEN_RELEASE, DOCKER, DOCKER_RELEASE), Optional.empty()
                )
            )
        );
    }

    @Test
    void namesEachToolThatDepartsAndThenHowToInstallThePins() {
        List<String> problems = problems(HOST, Map.of(JDK, "Oracle Corporation 25.0.1+8-LTS"), Optional.empty());
        assertAll(
            () -> assertEquals(3, problems.size(), problems.toString()),
            () -> assertEquals(
                "The build runs jdk Oracle Corporation 25.0.1+8-LTS, and the toolchain manifest pins jdk " + JDK_BUILD,
                problems.getFirst()
            ),
            () -> assertEquals(
                "The build runs no maven, and the toolchain manifest pins maven " + MAVEN_RELEASE, problems.get(1)
            ),
            () -> assertTrue(problems.getLast().startsWith("Install the pinned toolchain"), problems.getLast())
        );
    }

    @Test
    void holdsTheToolsOfTheDevelopmentContainerToTheirReleaseThereAlone() {
        Map<String, String> found = Map.of(JDK, JDK_BUILD, MAVEN, MAVEN_RELEASE, DOCKER, "28.5.0");
        List<String> inside = problems(CONTAINER, found, Optional.empty());
        assertAll(
            () -> assertEquals(List.of(), problems(HOST, found, Optional.empty())),
            () -> assertEquals(
                "The build runs docker 28.5.0, and the toolchain manifest pins docker " + DOCKER_RELEASE, inside
                    .getFirst()
            )
        );
    }

    @Test
    void refusesAContinuousIntegrationBuildOutsideTheDevelopmentContainer() {
        Map<String, String> found = Map.of(JDK, JDK_BUILD, MAVEN, MAVEN_RELEASE, DOCKER, DOCKER_RELEASE);
        List<String> outside = problems(new Machine(true, false, false), found, Optional.empty());
        assertAll(
            () -> assertEquals(1, outside.size(), outside.toString()),
            () -> assertTrue(
                outside.getFirst().startsWith("CI is true, so the build must run inside"), outside.toString()
            ),
            () -> assertEquals(List.of(), problems(new Machine(true, true, false), found, Optional.empty()))
        );
    }

    @Test
    void asksExtendedVerificationAloneForADockerDaemon() {
        Map<String, String> host = Map.of(JDK, JDK_BUILD, MAVEN, MAVEN_RELEASE);
        Machine extended = new Machine(false, false, true);
        assertAll(
            () -> assertEquals(List.of(), problems(HOST, host, Optional.empty())),
            () -> assertTrue(
                problems(extended, host, Optional.empty()).getFirst()
                    .endsWith(
                        "none answered docker version; start Docker Engine, or Colima on macOS;"
                            + " it reported: Cannot connect to the daemon"
                    )
            ),
            () -> assertEquals(List.of(), problems(extended, host, Optional.of("29.5.2"))),
            () -> assertEquals(
                List.of("This machine runs Docker daemon 28.5.0, and Extended verification needs 29.0.0 or later"),
                problems(extended, host, Optional.of("28.5.0"))
            )
        );
    }

    @Test
    void holdsTheDaemonOfTheDevelopmentContainerToThePinnedRelease() {
        Map<String, String> found = Map.of(JDK, JDK_BUILD, MAVEN, MAVEN_RELEASE, DOCKER, DOCKER_RELEASE);
        Machine extended = new Machine(false, true, true);
        assertAll(
            () -> assertEquals(List.of(), problems(extended, found, Optional.of(DOCKER_RELEASE))),
            () -> assertEquals(
                List.of(
                    "The dev container runs Docker daemon 29.10.1, and the toolchain manifest pins docker "
                        + DOCKER_RELEASE
                ),
                problems(extended, found, Optional.of("29.10.1"))
            )
        );
    }

    @Test
    void holdsAHostDaemonToThePinnedReleaseWhenTheManifestNamesNoMinimum() {
        Map<String, String> pins = Map.of("docker.version", DOCKER_RELEASE, "docker.scope", "devcontainer");
        ToolchainCheck check = new ToolchainCheck(
            new ToolchainManifest(pins), new Machine(false, false, true), new Probe(Map.of(), Optional.of("29.5.2"))
        );
        assertEquals(
            List.of(
                "This machine runs Docker daemon 29.5.2, and Extended verification needs " + DOCKER_RELEASE
                    + " or later"
            ),
            check.problems()
        );
    }

    @Test
    void holdsABrowserToTheDirectoryItsVariableNames() {
        Map<String, String> pins = Map.of(
            "chromium.version", "159.0.8154.6", "chromium.directory", "browsers/chromium-1255",
            "chromium.variable", BROWSERS
        );
        assertAll(
            () -> assertEquals(List.of(), browserProblems(pins, Map.of(BROWSERS, "chromium-1255"))),
            () -> assertEquals(
                List.of(
                    "The build runs no chromium, and the toolchain manifest pins chromium 159.0.8154.6; it reported: "
                        + BROWSERS + " names no directory that holds chromium-1255"
                ),
                browserProblems(pins, Map.of(BROWSERS, "chromium-1248")).subList(0, 1)
            ),
            () -> assertEquals(2, browserProblems(pins, Map.of()).size(), "the problem and the remedy")
        );
    }

    private static List<String> browserProblems(Map<String, String> pins, Map<String, String> found) {
        return new ToolchainCheck(new ToolchainManifest(pins), HOST, new Probe(found, Optional.empty())).problems();
    }

    private static List<String> problems(Machine machine, Map<String, String> found, Optional<String> daemon) {
        return new ToolchainCheck(new ToolchainManifest(PINS), machine, new Probe(found, daemon)).problems();
    }

    /**
     * A machine whose tools answer with the given releases.
     *
     * @param found   the release of each tool on the machine, and the entry the directory of each variable holds
     * @param release the release of its Docker daemon, empty when none answers
     */
    private record Probe(Map<String, String> found, Optional<String> release) implements ToolProbe {

        @Override
        public ToolAnswer version(String tool) {
            return Optional.ofNullable(this.found.get(tool)).map(ToolAnswer::named).orElse(ToolAnswer.silent(""));
        }

        @Override
        public ToolAnswer daemon() {
            return this.release.map(ToolAnswer::named).orElse(ToolAnswer.silent("Cannot connect to the daemon"));
        }

        @Override
        public boolean holds(String variable, String entry) {
            return entry.equals(this.found.get(variable));
        }
    }
}

package eu.ciechanowiec.airness.maven.toolchain;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * What the toolchain check needs to know about the machine a build runs on.
 *
 * @param ci           whether a CI system runs the build, which every common one announces by setting {@code CI} to
 *                     {@code true}
 * @param devcontainer whether the build runs inside the dev container, which the marker its Dockerfile writes
 *                     identifies
 * @param extended     whether the build runs Extended verification, the one that needs a Docker daemon
 */
record Machine(boolean ci, boolean devcontainer, boolean extended) {

    /**
     * The file the dev container's Dockerfile writes and nothing else does.
     */
    static final Path MARKER = Path.of("/etc/airness/devcontainer");

    /**
     * The machine as its environment and file system describe it.
     *
     * @param environment the environment variables of the build
     * @param marker      the file that marks the dev container
     * @param extended    whether the build runs Extended verification
     * @return the machine
     */
    static Machine of(Map<String, String> environment, Path marker, boolean extended) {
        return new Machine(
            "true".equalsIgnoreCase(environment.getOrDefault("CI", "")), Files.isRegularFile(marker), extended
        );
    }
}

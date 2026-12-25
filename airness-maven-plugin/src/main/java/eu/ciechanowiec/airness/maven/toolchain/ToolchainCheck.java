package eu.ciechanowiec.airness.maven.toolchain;

import static eu.ciechanowiec.airness.maven.image.DockerImages.DOCKER;

import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolScope;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * Holds the tools a build runs with to the toolchain manifest, each by exact release.
 *
 * <p>How a tool was installed does not matter: a machine that runs the exact releases some other way passes. A
 * tool the manifest scopes to the dev container is held to its release there alone, and the system the dev
 * container image is built from is no tool on the path. Extended verification also needs a Docker daemon that
 * answers: inside the dev container the pinned one, and elsewhere one no older than the manifest's minimum.
 *
 * <p>A CI system announces itself by setting {@code CI} to {@code true}, and there the build must run inside the
 * dev container, so CI builds in the environment the manifest describes as a whole rather than in whatever a
 * hosted runner carries. A build on a developer's machine may run outside it.
 *
 * @param manifest the toolchain manifest
 * @param machine  the machine the build runs on
 * @param probe    asks the machine's tools for their releases
 */
record ToolchainCheck(ToolchainManifest manifest, Machine machine, ToolProbe probe) {

    private static final String REMEDY = "Install the pinned toolchain with sh .airness/toolchain.sh install and"
        + " build through sh .airness/toolchain.sh run mvn, or in a shell where"
        + " eval \"$(sh .airness/toolchain.sh env)\" activated it. A repository without .airness/toolchain.sh gets it"
        + " from mvn airness:assets-sync, which runs on any Java 25 with Maven 3.10.3 or later";
    private static final String OUTSIDE = "CI is true, so the build must run inside the dev container that"
        + " .devcontainer describes, and this machine carries no " + Machine.MARKER + " that marks it";
    private static final String SILENT = "Extended verification needs a Docker daemon, and none answered docker"
        + " version; start Docker Engine, or Colima on macOS";

    /**
     * Everything that departs from the manifest, one sentence each.
     *
     * @return the problems, empty when the build runs the pinned toolchain
     */
    List<String> problems() {
        List<String> departures = this.manifest.tools().stream()
            .filter(this::installed)
            .flatMap(tool -> this.departure(tool).stream())
            .toList();
        Stream<String> remedy = departures.isEmpty() ? Stream.empty() : Stream.of(REMEDY);
        boolean outside = this.machine.ci() && !this.machine.devcontainer();
        Stream<String> container = outside ? Stream.of(OUTSIDE) : Stream.empty();
        return Stream.of(container, departures.stream(), remedy, this.daemon()).flatMap(stream -> stream).toList();
    }

    private boolean installed(String tool) {
        ToolScope scope = this.manifest.scope(tool);
        boolean inside = scope == ToolScope.DEVCONTAINER && this.machine.devcontainer();
        return scope == ToolScope.EVERYWHERE || inside;
    }

    private Optional<String> departure(String tool) {
        String pinned = this.manifest.version(tool);
        ToolAnswer answer = this.manifest.directory(tool).map(directory -> this.located(tool, directory, pinned))
            .orElseGet(() -> this.probe.version(tool));
        Optional<String> found = answer.release();
        return found.filter(pinned::equals).isPresent() ? Optional.empty() : Optional.of(
            answer.explained(
                "The build runs %s, and the toolchain manifest pins %s %s".formatted(
                    found.map(release -> tool + ' ' + release).orElse("no " + tool), tool, pinned
                )
            )
        );
    }

    // A tool a program finds in the directory its variable names is that release when the directory holds it.
    private ToolAnswer located(String tool, String directory, String pinned) {
        String variable = this.manifest.variable(tool).orElseThrow(
            () -> new IllegalStateException("The toolchain manifest names no variable that leads to " + tool)
        );
        String entry = directory.substring(directory.lastIndexOf('/') + 1);
        return this.probe.holds(variable, entry) ? ToolAnswer.named(pinned)
            : ToolAnswer.silent(variable + " names no directory that holds " + entry);
    }

    private Stream<String> daemon() {
        Stream<Optional<String>> verdict = this.machine.extended()
            ? Stream.of(this.daemonDeparture(this.probe.daemon()))
            : Stream.empty();
        return verdict.flatMap(Optional::stream);
    }

    private Optional<String> daemonDeparture(ToolAnswer answer) {
        return answer.release().map(this::daemonDeparture).orElseGet(() -> Optional.of(answer.explained(SILENT)));
    }

    private Optional<String> daemonDeparture(String release) {
        String pinned = this.manifest.version(DOCKER);
        return this.machine.devcontainer() ? Optional.of(release).filter(found -> !found.equals(pinned)).map(
            found -> "The dev container runs Docker daemon %s, and the toolchain manifest pins docker %s".formatted(
                found, pinned
            )
        ) : this.older(release, this.manifest.minimum(DOCKER).orElse(pinned));
    }

    private Optional<String> older(String release, String minimum) {
        boolean old = new ComparableVersion(release).compareTo(new ComparableVersion(minimum)) < 0;
        return old ? Optional.of(
            "This machine runs Docker daemon %s, and Extended verification needs %s or later".formatted(
                release, minimum
            )
        ) : Optional.empty();
    }
}

package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.maven.report.evidence.OsvQuery;
import eu.ciechanowiec.airness.maven.report.evidence.RuntimeQueries;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * The Node and pnpm the toolchain manifest pins, as the node gates run them and the compliance report lists them.
 *
 * <p>The toolchain installs both, and the toolchain goal holds the ones on the path to their pins before any gate
 * runs, so a gate runs the {@code node} and {@code pnpm} it finds on the path. The report names each by the archive
 * the toolchain installs on this platform.
 *
 * @param manifest the toolchain manifest
 * @param platform the platform, as the manifest names it, such as {@code macos-arm64}
 */
public record NodeToolchain(ToolchainManifest manifest, String platform) {

    private static final String NODE = "node";
    private static final String PNPM = "pnpm";
    private static final String REMEDY = "; build through sh .airness/toolchain.sh run mvn, in a shell where"
        + " eval \"$(sh .airness/toolchain.sh env)\" activated the toolchain, or in the dev container";

    /**
     * The Node and pnpm the installed Airness release pins, for the platform this JVM runs on.
     *
     * @return the toolchain
     */
    public static NodeToolchain pinned() {
        return new NodeToolchain(ToolchainManifest.shipped(), ToolchainManifest.platform());
    }

    /**
     * Names the pinned versions for the build log.
     *
     * @return the description, such as {@code Node 26.13.1 and pnpm 12.23.0}
     */
    public String description() {
        return "Node " + this.manifest.version(NODE) + " and pnpm " + this.manifest.version(PNPM);
    }

    /**
     * The {@code node} and {@code pnpm} the first directory of the path that holds each names.
     *
     * @param path the path, as the {@code PATH} environment variable lists it
     * @return the executables
     * @throws IllegalStateException when the path holds either of them nowhere
     */
    public NodeTools onPath(String path) {
        return NodeTools.of(this.found(path, NODE), this.found(path, PNPM));
    }

    /**
     * The pinned Node and pnpm as the build tools the compliance report lists, each named by a package address
     * that carries the SHA-256 of the archive this platform installs.
     *
     * @param module the module whose node projects they ran in
     * @return Node, then pnpm
     */
    List<ReportPackage> packages(String module) {
        return List.of(
            this.manifest.listed(NODE, this.node(), this.platform, module),
            this.manifest.listed(PNPM, this.pnpm(), this.platform, module)
        );
    }

    /**
     * What OSV is asked about the pinned Node and pnpm.
     *
     * @return the queries, whose findings name each tool's package URL without its checksum
     */
    List<OsvQuery> queries() {
        return RuntimeQueries.all(List.of(this.node(), this.pnpm()));
    }

    private String node() {
        return RuntimeQueries.TOOLCHAIN + NODE + '@' + this.manifest.version(NODE);
    }

    private String pnpm() {
        return RuntimeQueries.PNPM + this.platform.replace("macos", "darwin") + '@' + this.manifest.version(PNPM);
    }

    private Path found(String path, String executable) {
        return Arrays.stream(path.split(File.pathSeparator))
            .filter(directory -> !directory.isEmpty())
            .map(directory -> Path.of(directory, executable))
            .filter(Files::isExecutable)
            .findFirst()
            .orElseThrow(
                () -> new IllegalStateException(
                    "No " + executable + " is on the path, and the node gates run the " + this.description()
                        + " the toolchain installs" + REMEDY
                )
            );
    }
}

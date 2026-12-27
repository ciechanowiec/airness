package eu.ciechanowiec.airness.maven.npm;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;

/**
 * One npm package a module's product ships: a package a workspace member reaches through its dependencies or
 * optional dependencies and that this host installed, so its license files were read.
 *
 * @param project the key of the node project that resolved it, {@code .} for the module itself
 * @param name    the package name, scoped or not
 * @param version the resolved version
 * @param purl    the package URL
 * @param license the declared license expression
 * @param notices the license, notice and copying files the package carries, by file name
 * @param edges   where the package stands in the dependency graph
 */
public record ShippedPackage(
    String project, String name, String version, String purl, String license, Map<String, String> notices, Edges edges
) {

    /**
     * Copies the notices, so a package cannot change after it was read.
     *
     * @param project the node project key
     * @param name    the package name
     * @param version the resolved version
     * @param purl    the package URL
     * @param license the declared license expression
     * @param notices the package's own license files
     * @param edges   the package's place in the dependency graph
     */
    public ShippedPackage {
        notices = Map.copyOf(notices);
    }

    /**
     * The shipped packages of every node project a module declares, read from the inventory
     * {@code node-gate-npm-inventory} wrote.
     *
     * <p>A build that skips tests runs that gate only in a module that builds its frontend with node-run, so there an
     * absent inventory is reported and passed over: such a build verifies nothing it ships either. In any other
     * build an absent inventory fails, as it fails every policy that reads it.
     *
     * @param module   the module
     * @param skipping whether the build skips tests and with them the gate that writes the inventory
     * @param log      where a passed-over node project is reported
     * @return the shipped packages, in inventory order
     */
    public static List<ShippedPackage> of(MavenProject module, boolean skipping, Log log) {
        return NpmEvidence.of(module).stream().flatMap(evidence -> shipped(evidence, skipping, log)).toList();
    }

    private static Stream<ShippedPackage> shipped(NpmEvidence evidence, boolean skipping, Log log) {
        boolean absent = !Files.isRegularFile(evidence.results().resolve(NpmEvidence.INVENTORY));
        if (skipping && absent) {
            log.warn(evidence.subject() + " left no npm inventory, so its packages are missing from the notices");
            return Stream.empty();
        }
        return evidence.packages().stream().filter(entry -> entry.production() && entry.installed()).map(
            entry -> new ShippedPackage(
                evidence.key(), entry.name(), entry.version(), entry.purl(), entry.license(), entry.notices(),
                entry.edges()
            )
        );
    }

    /**
     * Where a package stands in the dependency graph of its node project.
     *
     * @param direct   whether a member declares the package
     * @param requires the package URLs of the packages it depends on, shipped here or not
     */
    public record Edges(boolean direct, List<String> requires) {

        /**
         * The field that says whether a member declares a package.
         */
        public static final String DIRECT = "direct";

        /**
         * The field that lists what a package depends on.
         */
        public static final String REQUIRES = "requires";

        /**
         * Copies the package URLs, so the edges cannot change after they were read.
         *
         * @param direct   whether a member declares the package
         * @param requires the package URLs of the packages it depends on
         */
        public Edges {
            requires = List.copyOf(requires);
        }
    }
}

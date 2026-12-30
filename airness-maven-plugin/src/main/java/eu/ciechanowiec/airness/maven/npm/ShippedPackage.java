package eu.ciechanowiec.airness.maven.npm;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;

/**
 * One npm package a module's product ships: a package a workspace member reaches through its dependencies or
 * optional dependencies and that this host installed, so its license files were read, or one that such a package
 * carries inside itself.
 *
 * @param project the key of the node project that resolved it, {@code .} for the module itself
 * @param name    the package name, scoped or not
 * @param version the resolved version
 * @param purl    the package URL
 * @param license the license expression it declares, or the one its license file was recognized as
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
     * {@code node-gate-npm-inventory} wrote and from the evidence of what those packages carry, which
     * {@code node-gate-build} completes for a Next.js application.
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
        boolean absent = !evidence.present();
        if (skipping && absent) {
            log.warn(evidence.subject() + " left no npm inventory, so its packages are missing from the notices");
            return Stream.empty();
        }
        List<String> pending = evidence.carried().pending();
        if (!pending.isEmpty()) {
            log.warn(
                evidence.subject() + " holds the Next.js application(s) " + String.join(", ", pending) + ", and only"
                    + " the production build of the extended profile tells which packages their dependencies carry"
                    + " inside themselves the product ships, so the notices and the SBOM do not name those yet"
            );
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
     * @param carriers the package URLs of the packages that carry it inside themselves
     * @param carried  where the copy lies that its license was read from, empty for a package the lockfile resolves
     */
    public record Edges(
        boolean direct, List<String> requires, List<String> carriers, Optional<CarriedPlace> carried
    ) {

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
         * @param carriers the package URLs of the packages that carry it
         * @param carried  where the copy lies that its license was read from
         */
        public Edges {
            requires = List.copyOf(requires);
            carriers = List.copyOf(carriers);
        }

        /**
         * The place of a package the lockfile resolves.
         *
         * @param direct   whether a member declares the package
         * @param requires the package URLs of the packages it depends on
         */
        public Edges(boolean direct, List<String> requires) {
            this(direct, requires, List.of(), Optional.empty());
        }

        /**
         * This place with more dependencies.
         *
         * @param more the package URLs of further packages it depends on
         * @return the place, each dependency named once
         */
        Edges requiring(List<String> more) {
            return new Edges(
                this.direct, Stream.concat(this.requires.stream(), more.stream()).distinct().toList(), this.carriers,
                this.carried
            );
        }
    }
}

package eu.ciechanowiec.airness.maven.npm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import eu.ciechanowiec.airness.maven.node.project.PnpmLock;
import eu.ciechanowiec.airness.maven.report.evidence.MavenReportPolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.maven.project.MavenProject;

/**
 * The npm dependency evidence one declared node project left in its module's build directory.
 *
 * <p>{@code node-gate-npm-inventory} writes {@code dependencies.json} at {@code prepare-package} in every
 * build that judges anything, and under the extended profile {@code node-gate-npm-sbom} writes
 * {@code bom.cdx.json} beside it. {@code carried.json} lists the packages those packages carry inside themselves, which
 * {@code node-gate-build} completes for a Next.js application. The shared dependency policies read them from here. A
 * missing or unreadable file is a failure of the policy that needed it, never an empty inventory that passes.
 *
 * @param module    the id of the module that declares the node project
 * @param key       the node project's key, {@code .} for the module itself
 * @param directory the node project's directory
 * @param results   the node project's result directory
 */
public record NpmEvidence(String module, String key, Path directory, Path results) {

    /**
     * The format a CycloneDX bill of materials names in its format field.
     */
    public static final String CYCLONEDX = "CycloneDX";

    /**
     * The field a bill of materials names its format in.
     */
    public static final String FORMAT = "bomFormat";

    /**
     * The key under which an evidence file names the contract it was written to.
     */
    public static final String CONTRACT_FIELD = "contract";

    static final String INVENTORY = "dependencies.json";
    static final String SBOM = "bom.cdx.json";
    static final String PACKAGES = "packages";
    private static final String WIRING = "wiring.json";
    private static final String LOCKFILE = "lockfile";
    private static final int CONTRACT = 3;
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * The evidence of every node project a module declares. A harness parent declares none of its own, and a
     * listed directory that is no node project inside the module has none: node-projects reports it.
     *
     * @param project the module
     * @return the evidence locations, in declaration order
     */
    public static List<NpmEvidence> of(MavenProject project) {
        if (RepositoryProjects.harnessParent(project)) {
            return List.of();
        }
        Path build = Path.of(project.getBuild().getDirectory());
        String declared = project.getProperties().getProperty(NodeProjects.PROPERTY);
        return NodeProjects.of(project.getBasedir().toPath(), declared)
            .projects().stream()
            .filter(node -> !node.outside() && node.hasManifest())
            .map(node -> new NpmEvidence(project.getId(), node.key(), node.directory(), node.results(build)))
            .toList();
    }

    /**
     * The directories of every node project a module declares, which the suppression ceiling reads.
     *
     * @param project the module
     * @return the node project directories
     */
    public static List<Path> directories(MavenProject project) {
        return of(project).stream().map(NpmEvidence::directory).toList();
    }

    /**
     * Why the inventories of a module's node projects do not say what the product ships now, which only a build that
     * skips the gate writing them leaves: one is absent, or was written from another lockfile. A project whose packages
     * are all development dependencies ships none, so nothing is missing without its inventory.
     *
     * @param project the module
     * @return one reason per such node project
     */
    public static List<String> unusable(MavenProject project) {
        return of(project).stream().flatMap(evidence -> evidence.unusable().stream()).toList();
    }

    private Optional<String> unusable() {
        NpmLockfile lockfile = new NpmLockfile(this.directory.resolve(PnpmLock.NAME));
        Optional<String> reason = this.present()
            ? Optional.of(this.read(INVENTORY).path(LOCKFILE).asText())
                .filter(recorded -> !recorded.equals(lockfile.digest()))
                .map(_ -> this.subject() + " has an npm inventory of another " + PnpmLock.NAME)
            : Optional.of(this.subject() + " has no npm inventory");
        return reason.filter(_ -> lockfile.ships());
    }

    /**
     * Whether a production build told what some Next.js application of a module ships.
     *
     * @param project the module
     * @return whether the build gate left its evidence
     */
    public static boolean built(MavenProject project) {
        return of(project).stream()
            .filter(evidence -> Files.isRegularFile(evidence.results.resolve(CarriedPackages.FILE)))
            .anyMatch(evidence -> evidence.carried().built());
    }

    /**
     * The standalone outputs the production builds of a module's Next.js applications made.
     *
     * @param project the module
     * @return the directories
     */
    public static List<Path> outputs(MavenProject project) {
        return of(project).stream().flatMap(evidence -> evidence.carried().outputs().stream()).distinct().toList();
    }

    /**
     * The packages those outputs ship although the notices name only what production dependencies bring.
     *
     * @param project the module
     * @return one verdict per node project
     */
    public static List<Findings> traced(MavenProject project) {
        return of(project).stream()
            .map(evidence -> TracedPackages.in(evidence.carried().outputs(), evidence.packages())).toList();
    }

    /**
     * The verdicts of the license policy over every npm package a module's node projects resolve or ship.
     *
     * @param project the module
     * @return the verdicts
     */
    public static List<Findings> licenses(MavenProject project) {
        return new NpmLicenses(MavenReportPolicy.from(project)).findings(of(project));
    }

    /**
     * Whether the gate that writes the inventory left it, with the evidence of carried packages it writes beside it. An
     * earlier harness left the inventory alone.
     *
     * @return whether both files are there
     */
    boolean present() {
        return Stream.of(INVENTORY, CarriedPackages.FILE)
            .allMatch(file -> Files.isRegularFile(this.results.resolve(file)));
    }

    /**
     * The packages {@code dependencies.json} lists, followed by the ones those carry inside themselves.
     *
     * @return the packages
     * @throws IllegalStateException when the inventory is missing or malformed
     */
    List<NpmPackage> packages() {
        JsonNode inventory = this.read(INVENTORY);
        JsonNode packages = inventory.path(PACKAGES);
        if (
            inventory.path(CONTRACT_FIELD).asInt() != CONTRACT || !packages.isArray()
                || !packages.valueStream().allMatch(NpmEvidence::complete)
        ) {
            throw new IllegalStateException(
                this.subject() + ": " + INVENTORY + " is not the contract " + CONTRACT + " inventory, whose every"
                    + " package names a name, a version, a license, whether it is direct, installed and shipped,"
                    + " the license files it carries and what it requires"
            );
        }
        return this.carried(inventory.path(LOCKFILE).asText())
            .joined(packages.valueStream().map(NpmPackage::of).toList());
    }

    /**
     * The packages the shipped packages carry inside themselves, which {@code node-gate-npm-inventory} lists for every
     * member but a Next.js application, and {@code node-gate-build} for such an application once it is built.
     *
     * @return the carried packages
     * @throws IllegalStateException when the evidence is missing, malformed or of another lockfile than the inventory
     */
    CarriedPackages carried() {
        return this.carried(this.read(INVENTORY).path(LOCKFILE).asText());
    }

    private CarriedPackages carried(String lockfile) {
        JsonNode document = this.read(CarriedPackages.FILE);
        if (!CarriedPackages.complete(document, lockfile)) {
            throw new IllegalStateException(
                this.subject() + ": " + CarriedPackages.FILE + " does not list, for the lockfile of the inventory,"
                    + " every package another one carries with its name, version, license, carrier, path, whether it is"
                    + " merged and its license files"
            );
        }
        return CarriedPackages.of(document, CarriedLicense.declarations(this.base()));
    }

    /**
     * The base directory of the module, which the node project's key names its directory beneath.
     *
     * @return the directory
     */
    Path base() {
        int depth = ".".equals(this.key) ? 0 : Path.of(this.key).getNameCount();
        return this.directory.resolve("../".repeat(depth)).normalize();
    }

    /**
     * The CycloneDX document {@code node-gate-npm-sbom} wrote, completed with the packages others carry.
     *
     * @return the parsed document
     * @throws IllegalStateException when the document is missing or malformed
     */
    JsonNode sbom() {
        JsonNode document = this.read(SBOM);
        if (!CYCLONEDX.equals(document.path(FORMAT).asText())) {
            throw new IllegalStateException(this.subject() + ": " + SBOM + " is no CycloneDX document");
        }
        return this.carried().billed(document, this.packages());
    }

    /**
     * Whether the {@code wiring} gate failed for this project, which only a report-only build gets past. The
     * inventory written after it then describes packages the harness does not vouch for.
     *
     * @return whether the wiring result says failed
     */
    boolean wiringFailed() {
        Path result = this.results.resolve(WIRING);
        return Files.isRegularFile(result) && Optional.of(this.read(WIRING))
            .map(document -> "failed".equals(document.path("status").asText()))
            .orElse(false);
    }

    /**
     * Names the node project for a reader: the module and the key.
     *
     * @return the subject, such as {@code com.example:web:pom:1.0 node project .}
     */
    String subject() {
        return this.module + " node project " + this.key;
    }

    private JsonNode read(String file) {
        Path path = this.results.resolve(file);
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException(
                this.subject() + " has no " + file + " at " + path + ", so the policy that reads it fails rather than"
                    + " passing over an empty inventory"
            );
        }
        try {
            return JSON.readTree(path.toFile());
        } catch (IOException exception) {
            throw new IllegalStateException(this.subject() + ": " + file + " is unreadable", exception);
        }
    }

    // A field the inventory leaves out is refused rather than defaulted, so a drifted producer cannot make the
    // policies read a package as direct or installed when it said nothing.
    private static boolean complete(JsonNode entry) {
        boolean named = Stream.of("name", "version", "license").allMatch(field -> entry.path(field).isTextual());
        boolean flagged = Stream.of(ShippedPackage.Edges.DIRECT, "installed", "production")
            .allMatch(field -> entry.path(field).isBoolean());
        JsonNode notices = entry.path("notices");
        boolean noticed = notices.isObject()
            && notices.properties().stream().allMatch(notice -> notice.getValue().isTextual());
        return named && flagged && noticed && entry.path(ShippedPackage.Edges.REQUIRES).isArray();
    }
}

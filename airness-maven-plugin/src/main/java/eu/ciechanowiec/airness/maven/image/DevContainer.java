package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The dev container every repository Airness governs builds and develops in, read from the list of the packages its
 * image holds, which each Airness release carries.
 *
 * <p>The image is the same for every repository of one release, so Airness lists it once, when the image changes,
 * and every repository's Extended verification asks OSV about that list as it asks about the images the project
 * ships. Its findings are judged as those of the packages a Dockerfile installs itself: a system package fails once
 * Ubuntu has published a fixed version, which a later snapshot of the archive then holds, and is reported as awaiting
 * a fix until then, and a language package, such as an npm package Node.js bundles or a Go module a Docker
 * executable is built from, fails like any other. A finding is answered by an Airness release whose dev container
 * holds the fix or by an entry of the suppression document at the repository root that names the advisory and the
 * package's URL, with the same notes as every other entry.
 *
 * <p>The archives the toolchain installs, the JDK, Node.js and Chromium among them, belong to no ecosystem OSV reads,
 * and Java archives are left to the dependency scan, so the toolchain's freshness check is what holds them current.
 *
 * @param image     the image the list was made from, as the dev container configuration names it
 * @param inventory what the image holds
 */
public record DevContainer(String image, ImageInventory inventory) {

    /**
     * Where an Airness release carries the list, on the plugin's class path.
     */
    public static final String RESOURCE = "airness/devcontainer/inventory.json";

    /**
     * The name the dev container's findings are reported under, in place of a module.
     */
    public static final String MODULE = "dev container";

    /**
     * The dev container configuration, which names the image, relative to the repository root.
     */
    public static final String CONFIGURATION = ".devcontainer/devcontainer.json";

    private static final String DOCKERFILE = ".devcontainer/Dockerfile";
    private static final String IMAGE = "image";
    private static final String COMPONENTS = "components";
    private static final String PROPERTIES = "properties";
    private static final String NAME = "name";
    private static final String VERSION = "version";
    private static final String PURL = "purl";
    private static final Set<String> SOURCE_PROPERTIES = Set.of(
        "aquasecurity:trivy:SrcName", "aquasecurity:trivy:SrcVersion", "aquasecurity:trivy:SrcEpoch",
        "aquasecurity:trivy:SrcRelease"
    );
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * The dev container this release of Airness ships.
     *
     * @return the dev container, as its list names it
     * @throws IllegalStateException when the release carries no list
     */
    public static DevContainer shipped() {
        try (
            InputStream list = Optional.ofNullable(DevContainer.class.getClassLoader().getResourceAsStream(RESOURCE))
                .orElseThrow(
                    () -> new IllegalStateException(
                        "This Airness release carries no list of its dev container: " + RESOURCE
                    )
                )
        ) {
            return of(JSON.readTree(list));
        } catch (IOException exception) {
            throw new UncheckedIOException("The list of the dev container cannot be read", exception);
        }
    }

    /**
     * Reads a list of the dev container.
     *
     * @param list the list
     * @return the dev container
     */
    static DevContainer of(JsonNode list) {
        return new DevContainer(list.path(IMAGE).asText(), ImageInventory.of(list));
    }

    /**
     * The list of an image, made from the pinned scanner's document of it: the image it names, the operating
     * system, and every package with the fields its judgement reads, each package once, in the order of its URL and
     * without the architecture, so every machine lists one image alike.
     *
     * @param image the image
     * @param sbom  the scanner's document of the image
     * @return the list, as JSON
     */
    public static String listed(String image, JsonNode sbom) {
        ObjectNode list = JSON.createObjectNode().put(IMAGE, image);
        ArrayNode components = list.putArray(COMPONENTS);
        sbom.path(COMPONENTS).valueStream()
            .filter(component -> "operating-system".equals(component.path("type").asText())).findFirst()
            .ifPresent(
                system -> components.addObject().put("type", "operating-system")
                    .put(NAME, system.path(NAME).asText()).put(VERSION, system.path(VERSION).asText())
            );
        sbom.path(COMPONENTS).valueStream().filter(component -> !component.path(PURL).asText().isEmpty())
            .map(DevContainer::trimmed)
            .collect(
                Collectors.toMap(
                    component -> component.path(PURL).asText(), component -> component, (first, _) -> first,
                    TreeMap::new
                )
            ).values().forEach(components::add);
        try {
            return JSON.writer().with(SerializationFeature.INDENT_OUTPUT).writeValueAsString(list) + '\n';
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("The list of the dev container cannot be written", exception);
        }
    }

    /**
     * What OSV holds about the packages of the dev container.
     *
     * @param osv the vulnerability database
     * @return the advisories
     */
    public List<OsvAdvisory> findings(OsvScan osv) {
        return osv.findingsOf(this.inventory.queries(DOCKERFILE), MODULE);
    }

    /**
     * The findings as reported: those an entry names are mitigated by its notes, those of a system package Ubuntu
     * has published no fixed version of await a fix, and every other one is open.
     *
     * @param findings the advisories OSV holds about the dev container
     * @param entries  the entries of the suppression document at the repository root
     * @param today    the date the harness records its accounts on
     * @return the findings, judged
     */
    public List<ReportAdvisory> judged(List<OsvAdvisory> findings, List<SuppressionEntry> entries, LocalDate today) {
        return findings.stream().map(finding -> this.verdict(finding, entries, today)).toList();
    }

    /**
     * The entries that name a package of the dev container, by its package URL with any version, and excuse none of
     * its findings, such as one written for a version an Airness upgrade replaced.
     *
     * @param findings the advisories OSV holds about the dev container
     * @param entries  the entries of the suppression document at the repository root
     * @return each such entry, as its package URL and advisories
     */
    public List<String> unused(List<OsvAdvisory> findings, List<SuppressionEntry> entries) {
        return entries.stream().filter(this::names)
            .filter(entry -> findings.stream().noneMatch(finding -> excuses(entry, finding)))
            .map(entry -> entry.packageUrl().orElseThrow() + ' ' + entry.advisories())
            .toList();
    }

    /**
     * Whether an entry names a package of the dev container, by its package URL with any version.
     *
     * @param entry an entry of a suppression document
     * @return whether the dev container holds a package of that name
     */
    public boolean names(SuppressionEntry entry) {
        return entry.packageUrl().map(DevContainer::unversioned).filter(
            named -> this.inventory.packages().stream().map(ImagePackage::purl).map(DevContainer::unversioned)
                .anyMatch(named::equals)
        ).isPresent();
    }

    private ReportAdvisory verdict(OsvAdvisory finding, List<SuppressionEntry> entries, LocalDate today) {
        ReportAdvisory advisory = finding.advisory();
        Optional<ReportMitigation> mitigation = entries.stream().filter(entry -> excuses(entry, finding)).findFirst()
            .map(entry -> ReportMitigation.of(entry.notes(), false));
        boolean system = this.inventory.held(advisory.artifact()).filter(ImagePackage::system).isPresent();
        Optional<ReportMitigation> account = mitigation.or(
            () -> Optional.of(this.awaiting(advisory, today)).filter(_ -> system && !finding.fixed())
        );
        return new ReportAdvisory(
            advisory.identity(), advisory.severity(), advisory.artifact(), advisory.modules(), advisory.description(),
            account, advisory.aliases()
        );
    }

    private ReportMitigation awaiting(ReportAdvisory advisory, LocalDate today) {
        String source = this.inventory.held(advisory.artifact()).map(ImagePackage::source).orElse(advisory.artifact());
        String distribution = this.inventory.distributionName();
        return new ReportMitigation(
            distribution + " has published no fixed version of " + source + ", so no dev container can hold one.",
            "The check fails once " + distribution + " publishes a fixed version, which an Airness release then"
                + " installs in its dev container.",
            today.toString(), ReportMitigation.Kind.AWAITING_FIX
        );
    }

    private static boolean excuses(SuppressionEntry entry, OsvAdvisory finding) {
        return entry.excuses(finding.advisory().artifact(), List.copyOf(finding.identifiers()));
    }

    private static JsonNode trimmed(JsonNode component) {
        ObjectNode trimmed = JSON.createObjectNode().put(NAME, component.path(NAME).asText())
            .put(VERSION, component.path(VERSION).asText())
            .put(PURL, ImagePackage.withoutArchitecture(component.path(PURL).asText()));
        ArrayNode properties = trimmed.putArray(PROPERTIES);
        component.path(PROPERTIES).valueStream()
            .filter(property -> SOURCE_PROPERTIES.contains(property.path(NAME).asText()))
            .sorted(Comparator.comparing(property -> property.path(NAME).asText()))
            .forEach(
                property -> properties.addObject().put(NAME, property.path(NAME).asText())
                    .put("value", property.path("value").asText())
            );
        return trimmed;
    }

    private static String unversioned(String purl) {
        String unqualified = SuppressionEntry.unqualified(purl);
        int at = unqualified.lastIndexOf('@');
        return at < 0 ? unqualified : unqualified.substring(0, at);
    }
}

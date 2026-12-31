package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.report.PackageSuppressions;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.RuntimeQueries;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The dev container every repository Airness governs builds and develops in, read from the list of the packages its
 * image holds, which each Airness release carries.
 *
 * <p>The image is the same for every repository of one release, so Airness lists it once, when the image changes,
 * and its own Extended verification asks OSV about that list, which keeps Airness moving the snapshot of the archive
 * as fixes are published. A governed repository asks nothing about it: the dev container only builds and checks the
 * repository, which ships none of its packages. Its findings are judged as those of the packages a Dockerfile
 * installs itself: a system package fails once Ubuntu has published a fixed version, which a later snapshot of the
 * archive then holds, and is reported as awaiting a fix until then, and a language package, such as an npm package
 * Node.js bundles or a Go module a Docker executable is built from, fails like any other. A finding is answered by a
 * refresh whose image holds the fix or by an entry Airness records for it, with the same notes as every other entry.
 *
 * <p>The list leaves out the JDK and the Node.js the toolchain installs, because Extended verification looks them up as
 * the toolchain the build runs on: the JDK in every repository, and Node.js, with pnpm, where a module declares node
 * projects. pnpm stays in the list as the npm package it is published as, under a name OSV files no advisory by. Java
 * archives are left to the dependency scan, and Maven to the lookup of the toolchain, which doesn't cover the
 * libraries Maven bundles. The scanner finds nothing in the executable of jq, so the toolchain manifest adds it to the
 * list. Chromium belongs to no ecosystem OSV reads, so the toolchain's freshness check is what holds it current.
 *
 * @param image     the image the list was made from, as the dev container configuration names it
 * @param inventory what the image holds
 * @param assessed  the entries Airness recorded for the findings it assessed
 */
public record DevContainer(String image, ImageInventory inventory, List<SuppressionEntry> assessed) {

    /**
     * Where an Airness release carries the list, on the plugin's class path.
     */
    public static final String RESOURCE = "airness/devcontainer/inventory.json";

    /**
     * Where an Airness release carries the entries it recorded for the dev container, on the plugin's class path.
     */
    public static final String ASSESSED = "airness/devcontainer/suppressions.xml";

    /**
     * The name the dev container's findings are reported under, in place of a module.
     */
    public static final String MODULE = "dev container";

    /**
     * The dev container configuration, which names the image, relative to the repository root.
     */
    public static final String CONFIGURATION = ".devcontainer/devcontainer.json";

    private static final String DOCKERFILE = ".devcontainer/Dockerfile";
    private static final String JQ = "jq";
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

    public DevContainer {
        assessed = List.copyOf(assessed);
    }

    /**
     * The dev container this release of Airness ships.
     *
     * @return the dev container, as its list names it, with the entries Airness recorded for it
     * @throws IllegalStateException when the release carries no list or no entries
     */
    public static DevContainer shipped() {
        try {
            DevContainer listed = of(JSON.readTree(resource(RESOURCE)));
            return new DevContainer(
                listed.image(), withJq(listed.inventory()), PackageSuppressions.parsed(resource(ASSESSED))
                    .inForce(LocalDate.now(ZoneOffset.UTC))
            );
        } catch (JsonMappingException exception) {
            throw new IllegalStateException("The list of the dev container holds no JSON tree: " + RESOURCE, exception);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("The list of the dev container is no JSON: " + RESOURCE, exception);
        }
    }

    /**
     * Reads a list of the dev container, without entries of Airness.
     *
     * @param list the list
     * @return the dev container
     */
    static DevContainer of(JsonNode list) {
        return new DevContainer(list.path(IMAGE).asText(), ImageInventory.of(list), List.of());
    }

    // The scanner recognizes no package in the single executable jq is, so the toolchain manifest names it here.
    private static ImageInventory withJq(ImageInventory listed) {
        String version = ToolchainManifest.shipped().version(JQ);
        ImagePackage jq = new ImagePackage(
            RuntimeQueries.TOOLCHAIN + JQ + '@' + version, JQ, version, false, JQ, version, List.of()
        );
        return new ImageInventory(
            listed.distribution(), listed.release(), Stream.concat(listed.packages().stream(), Stream.of(jq)).toList()
        );
    }

    private static String resource(String name) {
        try (
            InputStream text = Optional.ofNullable(DevContainer.class.getClassLoader().getResourceAsStream(name))
                .orElseThrow(() -> new IllegalStateException("This Airness release carries no " + name))
        ) {
            return new String(text.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("The dev container's " + name + " cannot be read", exception);
        }
    }

    /**
     * The list of an image, made from the pinned scanner's document of it: the image it names, the operating
     * system, and every package with the fields its judgement reads, each package once, in the order of its URL and
     * without the architecture, so every machine lists one image alike. The toolchain's JDK and Node.js are left out.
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
            .filter(component -> !RuntimeQueries.runtime(component.path(PURL).asText()))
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
     * The findings as reported: those an entry of Airness names are mitigated by its notes, those of a system package
     * Ubuntu has published no fixed version of await a fix, and every other one is open.
     *
     * @param findings the advisories OSV holds about the dev container
     * @param today    the date the harness records its accounts on
     * @return the findings, judged
     */
    public List<ReportAdvisory> judged(List<OsvAdvisory> findings, LocalDate today) {
        return findings.stream().map(finding -> this.verdict(finding, today)).toList();
    }

    /**
     * The entries of Airness that excuse none of the findings, such as one a refresh made stale by installing the
     * fix, which Airness removes before it releases.
     *
     * @param findings the advisories OSV holds about the dev container
     * @return each such entry, as its package URL and advisories, the entries without one included as their
     *         advisories alone
     */
    public List<String> stale(List<OsvAdvisory> findings) {
        return this.assessed.stream().filter(entry -> findings.stream().noneMatch(finding -> excuses(entry, finding)))
            .map(DevContainer::described).toList();
    }

    // An entry as a reader finds it: its package URL, when it names one, and its advisories.
    private static String described(SuppressionEntry entry) {
        return String.join(
            " ", Stream.concat(entry.packageUrl().stream(), Stream.of(entry.advisories().toString())).toList()
        );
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

    private ReportAdvisory verdict(OsvAdvisory finding, LocalDate today) {
        ReportAdvisory advisory = finding.advisory();
        Optional<ReportMitigation> mitigation = this.assessed.stream().filter(entry -> excuses(entry, finding))
            .findFirst().map(entry -> ReportMitigation.of(entry.notes(), true));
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
        return entry.excuses(finding.advisory().artifact(), finding.advisory().identity(), finding.identifiers());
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

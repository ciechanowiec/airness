package eu.ciechanowiec.airness.maven.npm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck.Declaration;
import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
import eu.ciechanowiec.airness.maven.report.evidence.PackageUrl;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The packages the shipped packages of one node project carry inside themselves, as {@code carried.json} lists them.
 *
 * <p>The inventory gate lists what the dependencies of every member but a Next.js application carry. What such an
 * application ships is known only from its production build, so it stays pending until the build gate lists what the
 * build kept or merged. The inventory and the bill of materials of the lockfile are both completed from here, so the
 * license check, the notices and every bill name the same packages.
 *
 * @param packages the carried packages, each once, in the order of their package URLs
 * @param merged   the package URL of each whose code reaches the product inside another file, also where its own files
 *                 ship too
 * @param declared the component of every declaration a carried package takes its license from
 * @param pending  the members whose production build has not said what they ship
 * @param outputs  the standalone outputs the builds made, which the notices travel in
 * @param built    whether some production build said what it ships
 */
record CarriedPackages(
    List<NpmPackage> packages, Set<String> merged, Set<String> declared, List<String> pending, List<Path> outputs,
    boolean built
) {

    /**
     * The evidence file the inventory gate and the build gate write.
     */
    static final String FILE = "carried.json";

    private static final int CONTRACT = 1;
    private static final String BUILDS = "builds";
    private static final String PENDING = "pending";
    private static final String STANDALONE = "standalone";
    private static final String NAME = "name";
    private static final String VERSION = "version";
    private static final String CARRIER = "carrier";
    private static final String PATH = "path";
    private static final String MERGED = "merged";
    private static final String REF = "ref";

    CarriedPackages {
        packages = List.copyOf(packages);
        merged = Set.copyOf(merged);
        declared = Set.copyOf(declared);
        pending = List.copyOf(pending);
        outputs = List.copyOf(outputs);
    }

    /**
     * Whether a document is evidence of a lockfile in the shape this class reads.
     *
     * @param document the document
     * @param lockfile the digest of the lockfile the inventory was written from
     * @return whether every field is there
     */
    static boolean complete(JsonNode document, String lockfile) {
        boolean current = document.path(NpmEvidence.CONTRACT_FIELD).asInt() == CONTRACT
            && lockfile.equals(document.path("lockfile").asText());
        boolean listed = Stream.of(PENDING, BUILDS, NpmEvidence.PACKAGES)
            .allMatch(field -> document.path(field).isArray());
        boolean built = document.path(BUILDS).valueStream().allMatch(CarriedPackages::recorded);
        return current && listed && built && copies(document).allMatch(CarriedPackages::complete);
    }

    private static boolean complete(JsonNode copy) {
        return Stream.of(NAME, VERSION, NpmPackage.LICENSE, CARRIER, PATH)
            .allMatch(field -> copy.path(field).isTextual()) && copy.path(MERGED).isBoolean()
            && copy.path(NpmPackage.NOTICES).isObject()
            && copy.path(NpmPackage.NOTICES).properties().stream().allMatch(notice -> notice.getValue().isTextual());
    }

    private static boolean recorded(JsonNode build) {
        return build.path(STANDALONE).isTextual()
            && Stream.of(NpmEvidence.PACKAGES, "unmapped").allMatch(field -> build.path(field).isArray());
    }

    /**
     * Reads the evidence.
     *
     * @param document     the document
     * @param declarations the declarations of carried packages the module holds
     * @return the carried packages
     */
    static CarriedPackages of(JsonNode document, Map<String, Declaration> declarations) {
        List<Copy> copies = copies(document).map(copy -> Copy.of(copy, declarations)).toList();
        Map<String, List<Copy>> named = copies.stream().collect(
            Collectors.groupingBy(copy -> copy.place().purl(), TreeMap::new, Collectors.toList())
        );
        return new CarriedPackages(
            named.values().stream().map(Copy::joined).toList(),
            copies.stream().filter(Copy::merged).map(copy -> copy.place().purl())
                .collect(Collectors.toUnmodifiableSet()),
            copies.stream().filter(copy -> copy.license().declaration().isPresent()).map(Copy::component)
                .collect(Collectors.toUnmodifiableSet()),
            document.path(PENDING).valueStream().map(JsonNode::asText).toList(),
            document.path(BUILDS).valueStream().map(build -> build.path(STANDALONE).asText())
                .filter(output -> !output.isEmpty()).map(Path::of).toList(),
            !document.path(BUILDS).isEmpty()
        );
    }

    private static Stream<JsonNode> copies(JsonNode document) {
        return Stream.concat(
            document.path(NpmEvidence.PACKAGES).valueStream(),
            document.path(BUILDS).valueStream().flatMap(build -> build.path(NpmEvidence.PACKAGES).valueStream())
        );
    }

    /**
     * Completes the packages of the lockfile. A carried package the project also installs under the same name and
     * version is that package, which ships now even where only development dependencies reach it, and under the license
     * of
     * the copy as well.
     *
     * @param resolved the packages of the lockfile
     * @return them, each requiring what it carries, then the carried packages the lockfile does not resolve
     */
    List<NpmPackage> joined(Collection<NpmPackage> resolved) {
        Map<String, NpmPackage> inside = this.packages.stream()
            .collect(Collectors.toUnmodifiableMap(NpmPackage::purl, Function.identity()));
        Set<String> known = resolved.stream().filter(NpmPackage::installed).map(NpmPackage::purl)
            .collect(Collectors.toUnmodifiableSet());
        Set<String> elsewhere = resolved.stream().map(NpmPackage::purl).filter(purl -> !known.contains(purl))
            .filter(inside::containsKey).collect(Collectors.toUnmodifiableSet());
        Map<String, List<String>> edges = this.edges();
        return Stream.concat(
            resolved.stream().filter(entry -> !elsewhere.contains(entry.purl())).map(
                entry -> Optional.ofNullable(inside.get(entry.purl())).map(entry::shippedAs).orElse(entry)
                    .requiring(edges.getOrDefault(entry.purl(), List.of()))
            ), this.packages.stream().filter(entry -> !known.contains(entry.purl()))
        ).toList();
    }

    /**
     * The license that satisfies every one of several statements about one release.
     *
     * @param stated the license expression each statement settles, empty for one that settles none
     * @return the expression, empty when some statement settles none
     */
    static String required(List<String> stated) {
        List<String> distinct = stated.stream().distinct().sorted().toList();
        if (distinct.stream().anyMatch(String::isEmpty)) {
            return "";
        }
        return distinct.size() == 1 ? distinct.getFirst()
            : distinct.stream().map(expression -> '(' + expression + ')').collect(Collectors.joining(" AND "));
    }

    /**
     * Where a carried package lies.
     *
     * @param purl the package URL of a package
     * @return the place, empty for a package none carries
     */
    Optional<CarriedPlace> place(String purl) {
        return this.packages.stream().filter(entry -> purl.equals(entry.purl())).findFirst()
            .flatMap(entry -> entry.edges().carried());
    }

    // What each carrier carries, by its package URL.
    private Map<String, List<String>> edges() {
        return this.packages.stream().flatMap(
            entry -> entry.edges().carriers().stream().map(carrier -> Map.entry(carrier, entry.purl()))
        ).collect(
            Collectors.groupingBy(
                Map.Entry::getKey, TreeMap::new, Collectors.mapping(Map.Entry::getValue, Collectors.toList())
            )
        );
    }

    /**
     * Completes the bill of materials of the lockfile with the carried packages and with an edge to each from the
     * package that carries it.
     *
     * @param sbom   the CycloneDX document
     * @param joined the completed packages of the lockfile, whose licenses a carried copy can have changed
     * @return the completed document
     */
    JsonNode billed(JsonNode sbom, Collection<NpmPackage> joined) {
        ObjectNode document = sbom.deepCopy();
        Set<String> known = new HashSet<>(
            document.path(CycloneDx.COMPONENTS).valueStream()
                .map(each -> each.path(CycloneDx.REFERENCE).asText()).toList()
        );
        List<NpmPackage> added = this.packages.stream().filter(entry -> known.add(entry.purl())).toList();
        if (!this.packages.isEmpty()) {
            ArrayNode components = document.withArrayProperty(CycloneDx.COMPONENTS);
            components.valueStream().filter(ObjectNode.class::isInstance).map(ObjectNode.class::cast).forEach(
                component -> joined.stream().filter(entry -> this.place(entry.purl()).isPresent())
                    .filter(entry -> entry.purl().equals(component.path(CycloneDx.REFERENCE).asText()))
                    .forEach(entry -> licenses(component, entry))
            );
            added.forEach(entry -> components.add(component(entry)));
            ArrayNode dependencies = document.withArrayProperty(CycloneDx.DEPENDENCIES);
            this.edges().forEach((carrier, inside) -> link(dependencies, carrier, inside));
            added.forEach(entry -> link(dependencies, entry.purl(), List.of()));
        }
        return document;
    }

    private static void link(ArrayNode dependencies, String reference, Collection<String> inside) {
        ArrayNode dependsOn = dependencies.valueStream().filter(ObjectNode.class::isInstance)
            .map(ObjectNode.class::cast).filter(entry -> reference.equals(entry.path(REF).asText())).findFirst()
            .orElseGet(() -> dependencies.addObject().put(REF, reference)).withArrayProperty(CycloneDx.DEPENDS_ON);
        Set<String> present = dependsOn.valueStream().map(JsonNode::asText).collect(Collectors.toUnmodifiableSet());
        inside.stream().filter(each -> !present.contains(each)).forEach(dependsOn::add);
    }

    // The component in the shape the SBOM gate writes for a package of the lockfile.
    private static ObjectNode component(NpmPackage entry) {
        ObjectNode component = new ObjectMapper().createObjectNode().put("type", "library")
            .put(CycloneDx.REFERENCE, entry.purl());
        PackageUrl url = PackageUrl.parse(entry.purl());
        Stream.of(Map.entry("group", url.namespace()), Map.entry(NAME, url.name()), Map.entry(VERSION, url.version()))
            .filter(field -> !field.getValue().isEmpty())
            .forEach(field -> component.put(field.getKey(), field.getValue()));
        component.put("purl", entry.purl());
        licenses(component, entry);
        component.put("scope", "required");
        ArrayNode properties = component.putArray("properties");
        entry.edges().carried().ifPresent(
            carried -> properties.addObject().put(NAME, CarriedPlace.PROPERTY).put("value", carried.location())
        );
        return component;
    }

    private static void licenses(ObjectNode component, NpmPackage entry) {
        ArrayNode licenses = component.putArray("licenses");
        if (!entry.license().isEmpty()) {
            license(licenses.addObject(), entry);
        }
    }

    private static void license(ObjectNode choice, NpmPackage entry) {
        if (!SpdxLicenses.expression(entry.license())) {
            choice.putObject(NpmPackage.LICENSE).put(NAME, entry.license());
            return;
        }
        choice.put("expression", entry.license());
        if (entry.edges().carried().filter(CarriedPlace::concluded).isPresent()) {
            choice.put(CycloneDx.ACKNOWLEDGEMENT, CycloneDx.CONCLUDED);
        }
    }

    /**
     * One directory a package is carried in.
     *
     * @param name    its name, or for a directory that states none the carrier's followed by the path
     * @param version its version, empty when it states none
     * @param place   where it lies
     * @param merged  whether its code reaches the product inside another file
     * @param license its license, with the legal files the notices quote
     */
    private record Copy(
        String name, String version, CarriedPlace place, boolean merged, CarriedLicense license
    ) {

        static Copy of(JsonNode copy, Map<String, Declaration> declarations) {
            String stated = copy.path(NAME).asText();
            String carrier = copy.path(CARRIER).asText();
            String path = copy.path(PATH).asText();
            String purl = CarriedPlace.purl(stated, copy.path(VERSION).asText(), carrier, path);
            PackageUrl url = PackageUrl.parse(purl);
            Map<String, String> notices = copy.path(NpmPackage.NOTICES).properties().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, notice -> notice.getValue().asText()));
            CarriedPlace place = new CarriedPlace(purl, carrier, path, false);
            CarriedLicense license = CarriedLicense.of(
                copy.path(NpmPackage.LICENSE).asText(), notices, Optional.ofNullable(
                    declarations.get(CarriedLicense.component(url.qualified(), url.version(), place))
                )
            );
            return new Copy(
                url.qualified(), url.version(), new CarriedPlace(purl, carrier, path, license.concluded()),
                copy.path(MERGED).asBoolean(), license
            );
        }

        String component() {
            return CarriedLicense.component(this.name, this.version, this.place);
        }

        // Several carriers can hold one release, and a publisher can copy another's name and version, so no copy
        // answers for another: each settles its own license, and where they differ every one is required.
        static NpmPackage joined(List<Copy> copies) {
            Copy first = copies.getFirst();
            return new NpmPackage(
                first.name(), first.version(), expression(copies),
                new ShippedPackage.Edges(
                    false, List.of(), copies.stream().map(copy -> NpmPackage.packageUrl(copy.place().carrier()))
                        .distinct().sorted().toList(),
                    Optional.of(first.place())
                ), true, true, texts(copies)
            );
        }

        private static String expression(List<Copy> copies) {
            return required(copies.stream().map(copy -> copy.license().expression()).toList());
        }

        // The texts of every copy, one that differs under the same file name told apart by where it is carried.
        private static Map<String, String> texts(List<Copy> copies) {
            Map<String, String> texts = new TreeMap<>();
            copies.forEach(
                copy -> copy.license().notices().forEach(
                    (file, text) -> {
                        String known = texts.putIfAbsent(file, text);
                        if (!text.equals(Optional.ofNullable(known).orElse(text))) {
                            texts.put(file + " (carried at " + copy.place().location() + ')', text);
                        }
                    }
                )
            );
            return texts;
        }
    }
}

package eu.ciechanowiec.airness.maven.report.evidence;

import eu.ciechanowiec.airness.governance.report.ReportPackage;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A package URL that names a package outside Maven, an npm package or a pinned build tool, in the report or in a
 * module's SBOM.
 *
 * <p>The report names a Maven artifact by its coordinate and anything else by its package URL, so one
 * inventory can hold both. A {@code checksum} qualifier, which the pinned toolchain carries, becomes the
 * component's hash in the SBOM. A URL with a subpath names a part of a package, such as a directory under terms of its
 * own, whose name is the package's followed by that path.
 *
 * @param text      the whole package URL
 * @param namespace the decoded namespace, such as an npm scope, empty when there is none
 * @param name      the decoded name, with the subpath of a part of a package
 * @param version   the decoded version, empty when there is none
 * @param sha256    the SHA-256 the {@code checksum} qualifier names, empty when there is none
 */
public record PackageUrl(String text, String namespace, String name, String version, String sha256) {

    private static final Pattern SHAPE = Pattern.compile(
        "^pkg:[a-z0-9.+-]+/(?:(?<namespace>[^/@?]+)/)?(?<name>[^@?#]+)(?:@(?<version>[^?#]+))?"
            + "(?:\\?(?<qualifiers>[^#]*))?(?:#(?<subpath>.+))?$"
    );
    private static final Pattern CHECKSUM = Pattern.compile("(?:^|&)checksum=sha256:(?<hash>[0-9a-f]{64})(?:&|$)");

    /**
     * Reads a package URL.
     *
     * @param text the package URL
     * @return the parts it names
     * @throws IllegalArgumentException when the text is no package URL
     */
    public static PackageUrl parse(String text) {
        Matcher match = SHAPE.matcher(text);
        if (!match.matches()) {
            throw new IllegalArgumentException("Not a package URL: " + text);
        }
        String qualifiers = Optional.ofNullable(match.group("qualifiers")).orElse("");
        String subpath = Optional.ofNullable(match.group("subpath")).map(path -> '/' + path).orElse("");
        Matcher checksum = CHECKSUM.matcher(qualifiers);
        return new PackageUrl(
            text, decoded(Optional.ofNullable(match.group("namespace")).orElse("")),
            decoded(match.group("name") + subpath),
            // A plus is written as itself or encoded, and decoding would read the first as a space.
            decoded(Optional.ofNullable(match.group("version")).orElse("").replace("+", "%2B")), checksum.find()
                ? checksum.group("hash") : ""
        );
    }

    /**
     * The name with the namespace before it, as a registry knows the package.
     *
     * @return such as {@code @scope/kit}
     */
    public String qualified() {
        return this.namespace.isEmpty() ? this.name : this.namespace + '/' + this.name;
    }

    /**
     * The CycloneDX component this package URL names, a container for a container image and a library for any other
     * package.
     *
     * @param licenses   the component's license choices
     * @param properties the component's properties
     * @return the component, referenced by this package URL
     */
    public Map<String, Object> component(List<Map<String, Object>> licenses, List<Map<String, Object>> properties) {
        Map<String, Object> component = new LinkedHashMap<>();
        component.put("type", this.text.startsWith(ReportPackage.CONTAINER) ? "container" : "library");
        component.put("bom-ref", this.text);
        Stream.of(Map.entry("group", this.namespace), Map.entry("version", this.version))
            .filter(entry -> !entry.getValue().isEmpty())
            .forEach(entry -> component.put(entry.getKey(), entry.getValue()));
        component.put("name", this.name);
        component.put("purl", this.text);
        if (!this.sha256.isEmpty()) {
            component.put("hashes", List.of(Map.of("alg", "SHA-256", "content", this.sha256)));
        }
        component.put("licenses", licenses);
        component.put("properties", properties);
        return Map.copyOf(component);
    }

    private static String decoded(String part) {
        return URLDecoder.decode(part, StandardCharsets.UTF_8);
    }
}

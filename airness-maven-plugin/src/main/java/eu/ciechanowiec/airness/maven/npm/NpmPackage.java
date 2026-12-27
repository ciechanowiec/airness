package eu.ciechanowiec.airness.maven.npm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * One resolved npm package as the inventory lists it.
 *
 * @param name       the package name, scoped or not
 * @param version    the resolved version
 * @param license    the declared license expression, empty when none is declared or it cannot be read here
 * @param edges      whether a member of the project depends on it directly, and what a shipped package requires
 * @param installed  whether this host installed it, which a package limited to other platforms is not
 * @param production whether a member reaches it through its dependencies or optional dependencies, so the
 *                   product ships it
 * @param notices    the license, notice and copying files a shipped package carries, by file name
 */
record NpmPackage(
    String name, String version, String license, ShippedPackage.Edges edges, boolean installed, boolean production,
    Map<String, String> notices
) {

    static final String LICENSE = "license";
    private static final String NAME = "name";
    private static final String VERSION = "version";
    private static final String INSTALLED = "installed";
    private static final String PRODUCTION = "production";
    private static final String NOTICES = "notices";

    NpmPackage {
        notices = Map.copyOf(notices);
    }

    static NpmPackage of(JsonNode entry) {
        Map<String, String> notices = entry.path(NOTICES).properties().stream()
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, notice -> notice.getValue().asText()));
        List<String> requires = entry.path(ShippedPackage.Edges.REQUIRES).valueStream()
            .map(required -> packageUrl(required.asText())).toList();
        return new NpmPackage(
            entry.path(NAME).asText(), entry.path(VERSION).asText(), entry.path(LICENSE).asText(),
            new ShippedPackage.Edges(entry.path(ShippedPackage.Edges.DIRECT).asBoolean(), requires),
            entry.path(INSTALLED).asBoolean(), entry.path(PRODUCTION).asBoolean(), notices
        );
    }

    /**
     * The package URL, with a scope written as its encoded namespace, as the npm SBOM writes it.
     *
     * @return the package URL
     */
    String purl() {
        return this.version.isEmpty() ? packageUrl(this.name) : packageUrl(this.name + '@' + this.version);
    }

    /**
     * Whether a member of the project depends on the package directly.
     *
     * @return whether a member declares it
     */
    boolean direct() {
        return this.edges.direct();
    }

    private static String packageUrl(String coordinate) {
        return "pkg:npm/" + (coordinate.startsWith("@") ? "%40" + coordinate.substring(1) : coordinate);
    }
}

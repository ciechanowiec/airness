package eu.ciechanowiec.airness.maven.report.software;

import eu.ciechanowiec.airness.governance.software.SoftwareComponent;
import eu.ciechanowiec.airness.maven.report.evidence.PackageUrl;
import eu.ciechanowiec.airness.maven.shipped.ListedComponent;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How a registry names a component, read from the reference the SBOM names it by: a package URL, or the coordinate of a
 * Maven artifact, or the path of a file the project declares, which its own name stands for.
 *
 * @param name       the name
 * @param version    the version, empty when the reference states none
 * @param kind       the type of the package URL, {@code maven} for a coordinate
 * @param classifier what tells the archives of one Maven release apart, such as {@code linux-x86_64}, usually empty
 */
record ComponentNames(String name, String version, String kind, String classifier) {

    private static final String PURL = "pkg:";
    private static final String MAVEN = "maven";
    // A coordinate is group:artifact:type:version, or group:artifact:type:classifier:version.
    private static final int CLASSIFIED = 4;
    private static final int CLASSIFIER = 3;
    private static final String TOOLCHAIN = "toolchain/";
    private static final Pattern REGISTRY = Pattern.compile("[?&]repository_url=([^&#]+)");

    static ComponentNames of(String reference) {
        if (reference.startsWith(ListedComponent.FILE_REFERENCE)) {
            return new ComponentNames(reference.substring(reference.lastIndexOf('/') + 1), "", "file", "");
        }
        return reference.startsWith(PURL) ? addressed(reference) : coordinate(reference.split(":", -1));
    }

    private static ComponentNames coordinate(String... parts) {
        String classifier = parts.length > CLASSIFIED ? parts[CLASSIFIER] : "";
        return new ComponentNames(parts[0] + ':' + parts[1], parts[parts.length - 1], MAVEN, classifier);
    }

    private static ComponentNames addressed(String reference) {
        PackageUrl address = PackageUrl.parse(reference);
        String kind = reference.substring(PURL.length(), reference.indexOf('/'));
        String name = MAVEN.equals(kind) ? address.namespace() + ':' + address.name() : address.qualified();
        Matcher registry = REGISTRY.matcher(reference);
        String host = registry.find() ? registry.group(1) + '/' : "";
        return new ComponentNames(
            host + (name.startsWith(TOOLCHAIN) ? name.substring(TOOLCHAIN.length()) : name), address.version(), kind, ""
        );
    }

    SoftwareComponent.Identity identity(String reference) {
        return new SoftwareComponent.Identity(
            reference, this.classifier.isEmpty() ? this.name : this.name + ':' + this.classifier, this.version,
            this.kind
        );
    }

    /**
     * What a scanner's reference and the SBOM's have in common, whatever qualifiers either adds. A scanner names no
     * classifier, so its finding stands for every archive of the release.
     *
     * @return the key
     */
    String key() {
        return this.kind + '|' + this.name + '|' + this.version;
    }
}

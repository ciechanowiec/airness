package eu.ciechanowiec.airness.maven.npm;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Where a package lies that another package carries inside itself, which no lockfile names.
 *
 * @param purl      the package URL that identifies it
 * @param carrier   the package that carries it, as {@code <name>@<version>}
 * @param path      its directory within the carrier
 * @param concluded whether its license was recognized from the text of its license file rather than declared
 */
public record CarriedPlace(String purl, String carrier, String path, boolean concluded) {

    /**
     * The field under which an entry of the components file holds this.
     */
    public static final String FIELD = "carried";

    /**
     * The property of a CycloneDX component that says where a package is carried, as {@link #location()} writes it.
     */
    public static final String PROPERTY = "airness:carried";

    private static final char RELEASE = '@';

    /**
     * Reads a place back from the property of a CycloneDX component.
     *
     * @param purl      the component's package URL
     * @param location  the property's value
     * @param concluded whether the component's license is a concluded one
     * @return the place
     */
    public static CarriedPlace read(String purl, String location, boolean concluded) {
        // The name of a scoped carrier holds a slash before its version, and the path can hold an at sign after it.
        int path = location.indexOf('/', location.indexOf(RELEASE, 1));
        return new CarriedPlace(purl, location.substring(0, path), location.substring(path + 1), concluded);
    }

    /**
     * The package URL of a carried package. One that states a name and a version is the package the registry knows
     * under them. One that states no version is told apart by where it lies, since the version isn't known. A directory
     * that states no name is a part of its carrier.
     *
     * @param name    the stated name, or empty
     * @param version the stated version, or empty
     * @param carrier the package that carries it, as {@code <name>@<version>}
     * @param path    its directory within the carrier
     * @return the package URL
     */
    static String purl(String name, String version, String carrier, String path) {
        if (name.isEmpty()) {
            return NpmPackage.packageUrl(carrier) + '#' + encoded(path);
        }
        return version.isEmpty()
            ? NpmPackage.packageUrl(name) + "?carried_by=" + encoded(carrier) + "&path=" + encoded(path)
            : NpmPackage.packageUrl(name + RELEASE + version);
    }

    /**
     * Whether the package URL names a release a registry published, which a vulnerability database can be asked about.
     * It would answer for a URL without a version with every advisory the package ever had.
     *
     * @return whether the package states a name and a version
     */
    public boolean released() {
        return this.purl.indexOf('?') < 0 && this.purl.indexOf('#') < 0;
    }

    /**
     * The carrier and the directory within it, as one path.
     *
     * @return such as {@code next@16.5.3/dist/compiled/busboy}
     */
    public String location() {
        return this.carrier + '/' + this.path;
    }

    /**
     * The name of the package that carries it.
     *
     * @return the name, scoped or not
     */
    public String carrierName() {
        return this.carrier.substring(0, this.carrier.lastIndexOf(RELEASE));
    }

    /**
     * The version of the package that carries it.
     *
     * @return the version
     */
    public String carrierVersion() {
        return this.carrier.substring(this.carrier.lastIndexOf(RELEASE) + 1);
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20").replace("%2F", "/");
    }
}

package eu.ciechanowiec.airness.maven.node.project;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a {@code package.json} or a catalog asks for a dependency by.
 *
 * @param written the specifier, such as {@code 19.2.0}, {@code npm:react@18.3.1} or {@code workspace:*}
 */
record DependencySpecifier(String written) {

    private static final String ALIAS = "npm:";
    private static final Pattern EXACT = Pattern.compile(
        "=?v?(?<version>\\d+\\.\\d+\\.\\d+(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?)"
    );

    /**
     * The exact version it names, that of an alias included.
     *
     * @return the version, empty for a range, a protocol or a path
     */
    Optional<String> exact() {
        return Optional.of(EXACT.matcher(this.version())).filter(Matcher::matches)
            .map(matched -> matched.group("version"));
    }

    /**
     * Whether it leaves the version of a registry package open. A protocol or a path names no registry package.
     *
     * @return whether it asks the registry for anything but one exact version
     */
    boolean loose() {
        String version = this.version();
        boolean located = version.contains(":") || version.contains("/");
        return !located && this.exact().isEmpty();
    }

    // The version an alias asks for: npm:name@version or npm:@scope/name@version, none when it names no version.
    private String version() {
        if (!this.written.startsWith(ALIAS)) {
            return this.written;
        }
        int at = this.written.lastIndexOf('@');
        return at > ALIAS.length() ? this.written.substring(at + 1) : "";
    }
}

package eu.ciechanowiec.airness.governance.notices;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How the notices present a component: its kind and the short name and version a reader looks it up by, read from
 * the full identity the component is named with, which its section repeats so that nothing of it is lost.
 *
 * @param kind    what kind of component it is
 * @param display the short name: a Maven group and artifact, an npm package, a gem or a file name
 * @param version the version, {@link #NO_VERSION} when the identity states none
 * @param name    the full identity
 */
record ComponentIdentity(ComponentKind kind, String display, String version, String name) {

    /**
     * The version shown for a component whose identity states none.
     */
    static final String NO_VERSION = "-";

    /**
     * The order of the notices: by kind, then by the short name regardless of case, then by the identity itself, so
     * that the order never depends on the order the components came in.
     */
    static final Comparator<ComponentIdentity> ORDER = Comparator.comparing(ComponentIdentity::kind)
        .thenComparing(identity -> identity.display().toLowerCase(Locale.ROOT))
        .thenComparing(ComponentIdentity::display).thenComparing(ComponentIdentity::name);

    private static final String NPM = "pkg:npm/";
    private static final Pattern GEM = Pattern.compile("([^/]+?)-(\\d[^/]*)\\.gem");
    private static final Pattern NPM_EXTRAS = Pattern.compile("[?#].*");
    private static final String SEPARATOR = "/";
    private static final String COLON = ":";
    private static final int COORDINATE = 4;
    private static final int CLASSIFIED = 5;

    /**
     * Reads a component's identity: a Maven coordinate {@code group:artifact:type[:classifier]:version}, an npm
     * package URL, whose subpath names a part of the package, the declaration {@code <gem>-<version>.gem} of an
     * embedded Ruby gem, or anything else, such as a repository path or an address, which is named by its file name.
     *
     * @param name the component's full identity
     * @return how the notices present it
     */
    static ComponentIdentity of(String name) {
        if (name.startsWith(NPM)) {
            return npm(name);
        }
        return maven(name).or(() -> gem(name)).orElseGet(() -> other(name));
    }

    private static Optional<ComponentIdentity> maven(String name) {
        List<String> parts = List.of(name.split(COLON, -1));
        boolean coordinate = !name.contains(SEPARATOR) && parts.stream().noneMatch(String::isBlank)
            && Set.of(COORDINATE, CLASSIFIED).contains(parts.size());
        if (!coordinate) {
            return Optional.empty();
        }
        String classifier = parts.size() == CLASSIFIED ? COLON + parts.get(3) : "";
        return Optional.of(
            new ComponentIdentity(
                ComponentKind.MAVEN, parts.getFirst() + COLON + parts.get(1) + classifier, parts.getLast(), name
            )
        );
    }

    private static Optional<ComponentIdentity> gem(String name) {
        Matcher gem = GEM.matcher(name);
        return gem.matches() ? Optional.of(new ComponentIdentity(ComponentKind.GEM, gem.group(1), gem.group(2), name))
            : Optional.empty();
    }

    private static ComponentIdentity other(String name) {
        String file = name.substring(name.lastIndexOf(SEPARATOR) + 1);
        return new ComponentIdentity(ComponentKind.OTHER, file.isBlank() ? name : file, NO_VERSION, name);
    }

    private static ComponentIdentity npm(String name) {
        String path = NPM_EXTRAS.matcher(name.substring(NPM.length())).replaceFirst("");
        int separator = path.lastIndexOf('@');
        String packageName = separator > 0 ? path.substring(0, separator) : path;
        String version = separator > 0 && separator < path.length() - 1 ? path.substring(separator + 1) : NO_VERSION;
        int subpath = name.indexOf('#');
        String part = subpath < 0 ? "" : SEPARATOR + name.substring(subpath + 1);
        String decoded = URLDecoder.decode((packageName + part).replace("+", "%2B"), StandardCharsets.UTF_8);
        return new ComponentIdentity(ComponentKind.NPM, decoded, version, name);
    }

    /**
     * The short name and the version, as the index and the component's section heading show them.
     *
     * @return the title
     */
    String title() {
        return NO_VERSION.equals(this.version) ? this.display : this.display + ' ' + this.version;
    }

    /**
     * Whether the title leaves out part of the full identity, which the component's section then states.
     *
     * @return whether the full identity says more than the title
     */
    boolean abbreviated() {
        return !this.name.equals(this.title());
    }
}

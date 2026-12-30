package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;

/**
 * The components a dependency archive carries inside itself that no Maven metadata names: the Ruby gems it specifies
 * and the archives it nests in the layout of a Maven repository.
 *
 * <p>A gem is read from its specification at {@code specifications/<gem>.gemspec} or, for a default gem of a Ruby
 * runtime, {@code specifications/default/<gem>.gemspec}: its name, version, platform and licenses, which a declaration
 * {@code src/main/embedded/<gem>.gem.license} of the module overrides, and the legal files directly in its
 * directory {@code gems/<gem>/} that the finished archive ships. A nested archive is read from its path,
 * {@code <prefix><group path>/<artifactId>/<version>/<artifactId>-<version>.jar}. Where the group path begins is
 * known from the {@code META-INF/maven/<groupId>/<artifactId>/pom.properties} the nested archive carries, and an
 * archive that carries none, as the Bouncy Castle ones do, takes the prefix such an archive beside it proved. A nested
 * archive whose group nothing proves, or that follows no Maven layout, is left out rather than guessed. A nested
 * archive carries its legal files and takes the licenses its published Maven POM declares, or none when that POM
 * can't be read or declares none.
 */
@UtilityClass
public final class EmbeddedComponents {

    private static final Pattern SPECIFICATION = Pattern.compile(
        "(?<prefix>(?:.*/)?)specifications/(?:default/)?(?<stem>[^/]+)\\.gemspec"
    );
    // The stem of a specification, such as json-2.7.1-java: the name, the version, then the platform.
    private static final Pattern STEM = Pattern.compile("(?<name>.+?)-(?<version>\\d[^-]*)(?:-(?<platform>.+))?");
    private static final Pattern LAYOUT = Pattern.compile(
        "(?<path>(?:[^/]+/)+)(?<artifact>[^/]+)/(?<version>[^/]+)/\\k<artifact>-\\k<version>\\.jar"
    );
    private static final Pattern POM_PROPERTIES = Pattern.compile(
        "META-INF/maven/(?<group>[^/]+)/(?<artifact>[^/]+)/pom\\.properties"
    );
    private static final Pattern GROUP_ID = Pattern.compile("(?m)^[ \\t]*groupId[ \\t]*[=:][ \\t]*(\\S*)[ \\t]*$");
    private static final Pattern ASSIGNMENT = Pattern.compile("\\s*\\w+\\.(?<attribute>\\w+)\\s*=\\s*(?<value>.*)");
    private static final Pattern VALUE = Pattern.compile("\"(?<double>[^\"]*)\"|'(?<single>[^']*)'|%q\\{(?<q>[^}]*)}");
    private static final String NAME = "name";
    private static final String VERSION = "version";
    private static final String PLATFORM = "platform";
    private static final String PATH = "path";
    private static final String ARTIFACT = "artifact";
    private static final String RUBY = "ruby";
    private static final int SPECIFICATION_BYTES = 65_536;
    private static final int PROPERTIES_BYTES = 65_536;

    /**
     * The components each shipped dependency carries into a module's finished archive, a nested Maven archive with no
     * license until its published POM is read.
     *
     * @param module   the module, whose gem declarations override the licenses a gemspec declares
     * @param shipped  the dependencies the finished archive ships
     * @param finished the finished archive
     * @return what each dependency with an archive carries, by the dependency's identity, in the order given
     */
    public static Map<String, List<Embedded>> carried(
        MavenProject module, Collection<Artifact> shipped, Path finished
    ) {
        Map<String, String> declared = EmbeddedGems.declared(module);
        ContributedEntries contributed = ContributedEntries.of(finished);
        Map<String, List<Embedded>> carried = new LinkedHashMap<>();
        shipped.stream().filter(artifact -> Optional.ofNullable(artifact.getFile()).isPresent()).forEach(
            artifact -> carried.put(
                ModuleArtifacts.identity(artifact), contributed.read(
                    Objects.requireNonNull(artifact.getFile()).toPath(), contribution -> read(contribution, declared)
                )
            )
        );
        return carried;
    }

    /**
     * The gems and nested Maven archives a dependency archive contributes to the finished archive.
     *
     * @param contribution the open dependency archive
     * @param declared     the license each gem declaration of the module names, by the gem it declares
     * @return each component, in the order of the archive's entries, gems first
     */
    static List<Embedded> read(ContributedEntries.Contribution contribution, Map<String, String> declared) {
        return Stream.concat(gems(contribution, declared), archives(contribution)).toList();
    }

    private static Stream<Embedded> gems(ContributedEntries.Contribution contribution, Map<String, String> declared) {
        return contribution.contributed().flatMap(entry -> gem(contribution, entry, declared).stream());
    }

    private static Optional<Embedded> gem(
        ContributedEntries.Contribution contribution, ZipEntry entry, Map<String, String> declared
    ) {
        Matcher specification = SPECIFICATION.matcher(entry.getName());
        if (!specification.matches()) {
            return Optional.empty();
        }
        String directory = specification.group("prefix") + "gems/" + specification.group("stem") + '/';
        // The legal files directly in the gem's own directory. One deeper belongs to what the gem bundles.
        Map<String, String> notices = contribution.files().stream()
            .filter(file -> file.startsWith(directory) && file.indexOf('/', directory.length()) < 0)
            .filter(file -> contribution.contributes(file) && ReportNotices.notice(file))
            .flatMap(file -> contribution.legal(file).map(text -> Map.entry(file, text)).stream())
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        String gemspec = contribution.specification(entry, SPECIFICATION_BYTES).orElse("");
        return gem(specification.group("stem"), gemspec, declared).map(gem -> gem.noticed(notices));
    }

    // A gem from its specification, which names the gem as the specification's file name does when it does not.
    private static Optional<Embedded> gem(String stem, String gemspec, Map<String, String> declared) {
        Optional<String> name = attribute(gemspec, NAME).or(() -> stem(stem, NAME));
        Optional<String> version = attribute(gemspec, VERSION).or(() -> stem(stem, VERSION));
        String platform = attribute(gemspec, PLATFORM).or(() -> stem(stem, PLATFORM))
            .filter(value -> !RUBY.equals(value)).map(value -> "?platform=" + value).orElse("");
        List<String> licenses = Optional.ofNullable(declared.get(stem)).filter(license -> !license.isBlank())
            .map(List::of).orElseGet(() -> EmbeddedGems.licenses(gemspec));
        return name.flatMap(
            gem -> version.map(
                release -> new Embedded(
                    "pkg:gem/" + gem + '@' + release + platform, "", gem, release, licenses, Map.of()
                )
            )
        );
    }

    // A part of a specification's stem, which names the gem when its specification does not.
    private static Optional<String> stem(String stem, String part) {
        Matcher split = STEM.matcher(stem);
        return split.matches() ? Optional.ofNullable(split.group(part)) : Optional.empty();
    }

    // The first value a gemspec assigns to an attribute, as `s.version = "2.4.0".freeze` or
    // `s.version = Gem::Version.new("2.4.0")` writes it.
    private static Optional<String> attribute(String gemspec, String attribute) {
        return gemspec.lines().map(ASSIGNMENT::matcher).filter(Matcher::matches)
            .filter(line -> attribute.equals(line.group("attribute"))).findFirst()
            .map(line -> VALUE.matcher(line.group("value"))).filter(Matcher::find)
            .flatMap(EmbeddedComponents::quoted).map(String::strip).filter(value -> !value.isEmpty());
    }

    // The text of a quoted value, whichever of Ruby's quotes holds it.
    private static Optional<String> quoted(Matcher value) {
        return Stream.of(value.group("double"), value.group("single"), value.group("q")).flatMap(Stream::ofNullable)
            .findFirst();
    }

    private static Stream<Embedded> archives(ContributedEntries.Contribution contribution) {
        List<Matcher> nested = contribution.files().stream().map(LAYOUT::matcher).filter(Matcher::matches).toList();
        Map<String, String> proven = nested.stream().flatMap(
            layout -> group(contribution, layout).map(group -> Map.entry(layout.group(0), group)).stream()
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        Set<String> roots = nested.stream().flatMap(layout -> root(layout, proven).stream())
            .collect(Collectors.toUnmodifiableSet());
        return nested.stream().filter(layout -> contribution.contributes(layout.group(0)))
            .flatMap(layout -> archive(contribution, layout, proven, roots).stream());
    }

    // A nested archive, its group named by its own Maven properties or beneath a root another one proved.
    private static Optional<Embedded> archive(
        ContributedEntries.Contribution contribution, Matcher layout, Map<String, String> proven, Set<String> roots
    ) {
        String artifact = layout.group(ARTIFACT);
        String version = layout.group(VERSION);
        return Optional.ofNullable(proven.get(layout.group(0))).or(() -> rooted(layout.group(PATH), roots)).map(
            group -> new Embedded(
                "pkg:maven/" + group + '/' + artifact + '@' + version + "?type=jar", group, artifact, version,
                List.of(), contribution.nestedLegal(layout.group(0))
            )
        );
    }

    // The prefix of a nested archive's path that precedes the directories of the group its properties proved.
    private static Optional<String> root(Matcher layout, Map<String, String> proven) {
        String path = layout.group(PATH);
        return Optional.ofNullable(proven.get(layout.group(0)))
            .map(group -> path.substring(0, path.length() - path(group).length()));
    }

    // The group beneath the longest root that holds the path with at least one directory left.
    private static Optional<String> rooted(String path, Set<String> roots) {
        return roots.stream().filter(root -> path.startsWith(root) && path.length() > root.length())
            .max(Comparator.comparingInt(String::length))
            .map(root -> path.substring(root.length(), path.length() - 1).replace('/', '.'));
    }

    // The group the nested archive's own Maven properties name, when its path ends in that group's directories.
    @SneakyThrows
    private static Optional<String> group(ContributedEntries.Contribution contribution, Matcher layout) {
        try (ZipInputStream nested = new ZipInputStream(contribution.open(layout.group(0)))) {
            for (Optional<ZipEntry> entry = next(nested); entry.isPresent(); entry = next(nested)) {
                Matcher properties = POM_PROPERTIES.matcher(entry.get().getName());
                if (properties.matches() && layout.group(ARTIFACT).equals(properties.group(ARTIFACT))) {
                    String group = groupId(nested).orElse(properties.group("group"));
                    return Optional.of(group).filter(value -> layout.group(PATH).endsWith(path(value)));
                }
            }
        }
        return Optional.empty();
    }

    @SneakyThrows
    private static Optional<ZipEntry> next(ZipInputStream nested) {
        return Optional.ofNullable(nested.getNextEntry());
    }

    // The group a pom.properties names, read from its first lines as Maven writes them.
    @SneakyThrows
    private static Optional<String> groupId(ZipInputStream properties) {
        Matcher group = GROUP_ID.matcher(
            new String(properties.readNBytes(PROPERTIES_BYTES), StandardCharsets.ISO_8859_1)
        );
        return group.find() ? Optional.of(group.group(1)).filter(value -> !value.isEmpty()) : Optional.empty();
    }

    private static String path(String group) {
        return group.replace('.', '/') + '/';
    }

    /**
     * A component a dependency archive carries.
     *
     * @param reference the component's package URL, which also references it in the SBOM
     * @param group     the component's Maven group, empty for a gem
     * @param name      the component's name
     * @param version   the component's version
     * @param licenses  the licenses it is declared under, empty when nothing declares one
     * @param notices   the text of each legal file it carries, by its entry name
     */
    public record Embedded(
        String reference, String group, String name, String version, List<String> licenses, Map<String, String> notices
    ) {

        public Embedded {
            licenses = List.copyOf(licenses);
            notices = Map.copyOf(notices);
        }

        /**
         * This component under the licenses its published metadata declares.
         *
         * @param declared the licenses
         * @return the component
         */
        Embedded licensed(List<String> declared) {
            return new Embedded(this.reference, this.group, this.name, this.version, declared, this.notices);
        }

        /**
         * This component with the legal files it carries.
         *
         * @param carried the text of each legal file, by its entry name
         * @return the component
         */
        Embedded noticed(Map<String, String> carried) {
            return new Embedded(this.reference, this.group, this.name, this.version, this.licenses, carried);
        }

        /**
         * The CycloneDX component, its keys in the order the CycloneDX Maven plugin writes them.
         *
         * @return the component
         */
        Map<String, Object> component() {
            Map<String, Object> component = new LinkedHashMap<>();
            component.put("type", "library");
            component.put(CycloneDx.REFERENCE, this.reference);
            if (!this.group.isEmpty()) {
                component.put("group", this.group);
            }
            component.put("name", this.name);
            component.put("version", this.version);
            if (!this.licenses.isEmpty()) {
                component.put("licenses", ReportLicenseChoice.from(this.licenses));
            }
            component.put("purl", this.reference);
            return component;
        }
    }
}

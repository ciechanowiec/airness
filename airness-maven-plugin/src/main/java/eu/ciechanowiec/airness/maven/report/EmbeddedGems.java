package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * The Ruby gems the dependencies of a module's product embed without a license file of their own, each of which the
 * module declares under its embedded directory, so that the notices name it.
 *
 * <p>A library built on JRuby carries gems as entries of its archive: the specification of each at
 * {@code specifications/<gem>.gemspec} and its files under {@code gems/<gem>/}, beneath one common prefix. No Maven
 * metadata names them, and a gem whose directory holds directly no legal file the notices read reaches the product
 * unnamed. A legal file deeper in the gem belongs to what the gem bundles, such as a font, rather than to the gem. The
 * default gems JRuby specifies under {@code specifications/default/} are part of the runtime that carries them, so
 * they are left out, and so is a module that embeds nothing because it does not repackage. Only a gem the finished
 * archive ships counts: one whose specification is an entry of it, or one of a dependency archive it nests whole. A gem
 * a packaging filter leaves out of the product needs no declaration.
 */
@UtilityClass
public final class EmbeddedGems {

    /**
     * The suffix of a gem's declaration, which is named after the gem's specification without its extension.
     */
    public static final String DECLARATION = ".gem" + ProvenanceCheck.SIDECAR;

    private static final String GEM = ".gem";
    // The second group holds no slash, so a default gem's specification, one directory deeper, never matches.
    private static final Pattern SPECIFICATION = Pattern.compile("((?:.*/)?)specifications/([^/]+)\\.gemspec");
    private static final Pattern LICENSES = Pattern.compile("\\.licenses?\\s*=(.*)");
    private static final Pattern QUOTED = Pattern.compile("[\"']([^\"']+)[\"']");
    private static final int SPECIFICATION_BYTES = 65_536;
    private static final Set<String> ARCHIVES = Set.of(".jar", ".war");

    /**
     * The gems the module's product embeds without a license file or a declaration, and the gem declarations of the
     * module that no such gem requires.
     *
     * @param module   the module, with its runtime dependencies resolved
     * @param finished the module's finished archive
     * @return the two verdicts, or none for a module that does not repackage
     */
    public static List<Findings> findings(MavenProject module, Path finished) {
        if (!ThirdPartyNoticesMojo.repackages(module)) {
            return List.of();
        }
        Path base = module.getBasedir().toPath();
        List<String> declared = ProvenanceCheck.embedded(Repository.rootFrom(base), base).stream()
            .map(file -> String.valueOf(file.getFileName())).filter(name -> name.endsWith(GEM))
            .map(name -> name.substring(0, name.length() - GEM.length())).toList();
        Map<String, Path> archives = ThirdPartyNoticesMojo.thirdParty(module).stream().collect(
            Collectors.toMap(
                ModuleArtifacts::identity, artifact -> Objects.requireNonNull(artifact.getFile()).toPath(),
                (first, _) -> first
            )
        );
        return findings(archives, declared, entries(finished));
    }

    /**
     * Judges the gems some archives embed against the gems a module declares.
     *
     * @param archives each shipped dependency's archive, by its coordinate
     * @param declared the gems the module declares, each named after its specification without the extension
     * @param shipped  the entry names of the finished archive
     * @return the gems that need a declaration they lack, then the declarations no gem needs
     */
    static List<Findings> findings(Map<String, Path> archives, Collection<String> declared, Set<String> shipped) {
        Set<String> nested = shipped.stream().map(name -> name.substring(name.lastIndexOf('/') + 1))
            .collect(Collectors.toUnmodifiableSet());
        List<Gem> unlicensed = archives.entrySet().stream()
            .filter(archive -> ARCHIVES.stream().anyMatch(String.valueOf(archive.getValue())::endsWith))
            .flatMap(archive -> shippedGems(archive, nested, shipped).stream())
            .toList();
        Set<String> required = unlicensed.stream().map(Gem::name).collect(Collectors.toUnmodifiableSet());
        return List.of(
            new Findings(
                "Embedded Ruby gems with no license file of their own and no declaration (commit a <gem>" + DECLARATION
                    + " under " + ProvenanceCheck.EMBEDDED + " of the module that ships it, with"
                    + " SPDX-FileCopyrightText: and SPDX-License-Identifier: lines)",
                unlicensed.stream().filter(gem -> !declared.contains(gem.name())).map(Gem::describe).sorted()
                    .toList()
            ),
            new Findings(
                "Embedded-gem declarations that no gem the product ships without a license file requires"
                    + " (delete each)",
                declared.stream().filter(gem -> !required.contains(gem))
                    .map(gem -> ProvenanceCheck.EMBEDDED + '/' + gem + DECLARATION).sorted().toList()
            )
        );
    }

    // The gems of one archive the product ships: all of them when it nests the archive whole, otherwise those
    // whose specification the product carries.
    private static List<Gem> shippedGems(Map.Entry<String, Path> archive, Set<String> nested, Set<String> shipped) {
        boolean whole = nested.contains(String.valueOf(archive.getValue().getFileName()));
        return unlicensed(archive.getKey(), archive.getValue()).stream()
            .filter(gem -> whole || shipped.contains(gem.specification())).toList();
    }

    @SneakyThrows
    private static Set<String> entries(Path finished) {
        ReportNotices.readable(finished);
        try (ZipFile zip = new ZipFile(finished.toFile())) {
            return zip.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName)
                .collect(Collectors.toUnmodifiableSet());
        }
    }

    @SneakyThrows
    private static List<Gem> unlicensed(String coordinate, Path archive) {
        ReportNotices.readable(archive);
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            List<String> files = zip.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName).toList();
            return zip.stream().filter(entry -> !entry.isDirectory())
                .flatMap(entry -> gem(coordinate, zip, entry, files).stream()).toList();
        }
    }

    private static Optional<Gem> gem(String coordinate, ZipFile zip, ZipEntry entry, List<String> files) {
        Matcher specification = SPECIFICATION.matcher(entry.getName());
        if (!specification.matches()) {
            return Optional.empty();
        }
        String directory = specification.group(1) + "gems/" + specification.group(2) + '/';
        List<String> own = files.stream().filter(file -> file.startsWith(directory)).toList();
        return exempt(directory, own) ? Optional.empty()
            : Optional.of(new Gem(specification.group(2), entry.getName(), coordinate, licenses(zip, entry)));
    }

    // A gem whose directory holds nothing embeds nothing, and one with a legal file of its own is named by it.
    private static boolean exempt(String directory, List<String> own) {
        return own.isEmpty() || own.stream()
            .anyMatch(file -> file.indexOf('/', directory.length()) < 0 && ReportNotices.notice(file));
    }

    // The licenses a gemspec declares, as `s.licenses = ["MIT".freeze]` or `s.license = "MIT"` writes them.
    private static List<String> licenses(ZipFile zip, ZipEntry specification) {
        return ReportNotices.head(zip, specification, SPECIFICATION_BYTES).stream().flatMap(String::lines)
            .map(LICENSES::matcher).filter(Matcher::find)
            .flatMap(line -> QUOTED.matcher(line.group(1)).results().map(quoted -> quoted.group(1)))
            .toList();
    }

    /**
     * A gem an archive embeds without a license file.
     *
     * @param name          the gem's name and version, as its specification is named
     * @param specification the entry name of its specification
     * @param archive       the coordinate of the archive that embeds it
     * @param licenses      the licenses its specification declares
     */
    private record Gem(String name, String specification, String archive, List<String> licenses) {

        private Gem {
            licenses = List.copyOf(licenses);
        }

        String describe() {
            String declares = this.licenses.isEmpty() ? "no license" : String.join(", ", this.licenses);
            return this.name + " in " + this.archive + ", whose gemspec declares " + declares;
        }
    }
}

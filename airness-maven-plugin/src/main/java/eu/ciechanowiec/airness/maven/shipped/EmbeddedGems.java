package eu.ciechanowiec.airness.maven.shipped;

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
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * The Ruby gems the dependencies of a module's product embed without a license file of their own, each of which the
 * module declares under its embedded directory, so that the notices name it.
 *
 * <p>A library built on JRuby carries gems as entries of its archive: the specification of each at
 * {@code specifications/<gem>.gemspec} and its files under {@code gems/<gem>/}, beneath one common prefix. No Maven
 * metadata names them, and a gem whose directory holds directly no legal file the notices read reaches the product
 * unnamed. A legal file deeper in the gem belongs to what the gem bundles, such as a font, rather than to the gem. A
 * default gem, which a Ruby runtime such as JRuby specifies under {@code specifications/default/}, keeps its files
 * among the runtime's own rather than in a directory of its own, so it is named by the licenses its specification
 * states: one whose specification states none needs a declaration too. A module that does not repackage embeds
 * nothing and is left out. Only a gem the finished archive ships counts: one whose specification is an entry of it, or
 * one of a dependency archive it nests whole. A gem a packaging filter leaves out of the product needs no declaration.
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
    private static final Pattern DEFAULT = Pattern.compile("(?:.*/)?specifications/default/([^/]+)\\.gemspec");
    private static final Pattern LICENSES = Pattern.compile("\\.licenses?\\s*=(.*)");
    private static final Pattern QUOTED = Pattern.compile("[\"']([^\"']+)[\"']");
    private static final int SPECIFICATION_BYTES = 65_536;

    /**
     * The gems the module's product embeds without a license file or a declaration, and the gem declarations of the
     * module that no such gem requires.
     *
     * @param module   the module, with its runtime dependencies resolved
     * @param finished the module's finished archives, the attached ones included
     * @return the two verdicts, or none for a module that does not repackage
     */
    public static List<Findings> findings(MavenProject module, List<Path> finished) {
        if (!ThirdPartyNoticesMojo.repackages(module)) {
            return List.of();
        }
        Map<String, Path> archives = ThirdPartyNoticesMojo.thirdParty(module).stream().collect(
            Collectors.toMap(
                ModuleArtifacts::identity, artifact -> Objects.requireNonNull(artifact.getFile()).toPath(),
                (first, _) -> first
            )
        );
        return findings(
            archives, declared(module).keySet(), finished.stream().map(ContributedEntries::of).toList()
        );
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
        return findings(archives, declared, List.of(new ContributedEntries(shipped)));
    }

    // Every archive of the module is judged together, since a gem only one of them ships still needs its declaration.
    private static List<Findings> findings(
        Map<String, Path> archives, Collection<String> declared, List<ContributedEntries> finished
    ) {
        List<Gem> unlicensed = finished.stream().flatMap(
            contributed -> archives.entrySet().stream().flatMap(
                archive -> contributed.read(
                    archive.getValue(), contribution -> unlicensed(archive.getKey(), contribution)
                ).stream()
            )
        ).distinct().toList();
        Set<String> required = unlicensed.stream().map(Gem::name).collect(Collectors.toUnmodifiableSet());
        return List.of(
            new Findings(
                "Embedded Ruby gems with no license file of their own, or default gems whose gemspec states no license,"
                    + " and no declaration (commit a <gem>" + DECLARATION
                    + " under " + ProvenanceCheck.EMBEDDED + " of the module that ships it, with"
                    + " SPDX-FileCopyrightText: and SPDX-License-Identifier: lines)",
                unlicensed.stream().filter(gem -> !declared.contains(gem.name())).map(Gem::describe).sorted()
                    .toList()
            ),
            new Findings(
                "Embedded-gem declarations that no gem the product ships without a license file, and no default gem"
                    + " whose gemspec states no license, requires (delete each)",
                declared.stream().filter(gem -> !required.contains(gem))
                    .map(gem -> ProvenanceCheck.EMBEDDED + '/' + gem + DECLARATION).sorted().toList()
            )
        );
    }

    /**
     * The gems a module declares under its embedded directory, each by its specification without the extension.
     *
     * @param module the module
     * @return the license each declaration names, by the gem it declares; a declaration that names no single license
     *         maps to an empty license
     */
    static Map<String, String> declared(MavenProject module) {
        Path base = module.getBasedir().toPath();
        return ProvenanceCheck.embedded(Repository.rootFrom(base), base).stream()
            .filter(file -> String.valueOf(file.getFileName()).endsWith(GEM))
            .collect(
                Collectors.toUnmodifiableMap(
                    file -> {
                        String name = String.valueOf(file.getFileName());
                        return name.substring(0, name.length() - GEM.length());
                    },
                    file -> ProvenanceCheck.declaration(file).map(ProvenanceCheck.Declaration::license).orElse("")
                )
            );
    }

    // The gems the archive contributes whose directory holds no legal file of their own, and its default gems whose
    // specification states no license.
    private static List<Gem> unlicensed(String coordinate, ContributedEntries.Contribution contribution) {
        return contribution.contributed().flatMap(entry -> gem(coordinate, contribution, entry).stream()).toList();
    }

    private static Optional<Gem> gem(String coordinate, ContributedEntries.Contribution contribution, ZipEntry entry) {
        Matcher preinstalled = DEFAULT.matcher(entry.getName());
        if (preinstalled.matches()) {
            return stated(contribution, entry).isEmpty()
                ? Optional.of(
                    new Gem(preinstalled.group(1), coordinate, "a default gem whose gemspec states no license")
                ) : Optional.empty();
        }
        return installed(coordinate, contribution, entry);
    }

    // A gem with a directory of its own, which needs a declaration when that directory holds directly no legal file.
    private static Optional<Gem> installed(
        String coordinate, ContributedEntries.Contribution contribution, ZipEntry entry
    ) {
        Matcher specification = SPECIFICATION.matcher(entry.getName());
        if (!specification.matches()) {
            return Optional.empty();
        }
        String directory = specification.group(1) + "gems/" + specification.group(2) + '/';
        List<String> own = contribution.files().stream().filter(file -> file.startsWith(directory)).toList();
        List<String> licenses = stated(contribution, entry);
        String declares = licenses.isEmpty() ? "no license" : String.join(", ", licenses);
        return exempt(directory, own) ? Optional.empty()
            : Optional.of(new Gem(specification.group(2), coordinate, "whose gemspec declares " + declares));
    }

    // The licenses a gem's specification states.
    private static List<String> stated(ContributedEntries.Contribution contribution, ZipEntry specification) {
        return licenses(contribution.specification(specification, SPECIFICATION_BYTES).orElse(""));
    }

    // A gem whose directory holds nothing embeds nothing, and one with a legal file of its own is named by it.
    private static boolean exempt(String directory, List<String> own) {
        return own.isEmpty() || own.stream()
            .anyMatch(file -> file.indexOf('/', directory.length()) < 0 && ReportNotices.notice(file));
    }

    /**
     * The licenses a gemspec declares, as {@code s.licenses = ["MIT".freeze]} or {@code s.license = "MIT"} writes
     * them.
     *
     * @param gemspec the gemspec's text
     * @return each declared license, in the order the gemspec writes them
     */
    static List<String> licenses(String gemspec) {
        return gemspec.lines().map(LICENSES::matcher).filter(Matcher::find)
            .flatMap(line -> QUOTED.matcher(line.group(1)).results().map(quoted -> quoted.group(1)))
            .toList();
    }

    /**
     * A gem an archive embeds without a license file or a license its default specification states.
     *
     * @param name    the gem's name and version, as its specification is named
     * @param archive the coordinate of the archive that embeds it
     * @param account what makes the gem need a declaration: the licenses its specification declares, or that it is a
     *                default gem whose specification states none
     */
    private record Gem(String name, String archive, String account) {

        String describe() {
            return this.name + " in " + this.archive + ", " + this.account;
        }
    }
}

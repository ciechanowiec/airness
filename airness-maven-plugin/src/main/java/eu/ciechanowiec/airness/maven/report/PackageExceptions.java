package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.report.PackageSuppressions;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportImagePackage;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.CommaList;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.RuntimeQueries;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * The entries of a module's suppression documents that excuse a finding Dependency-Check never makes: of a runtime, the
 * JDK or the Maven the toolchain pins or the Node.js or Java an image of the module's own holds, or of a system package
 * that comes with the base of any image the module builds, those of its node projects included.
 *
 * <p>They stand in the document Dependency-Check reads for the module's dependencies, under the same rules. But
 * Dependency-Check scans neither, and fails on an entry that excuses nothing it scanned. So Dependency-Check reads the
 * document without these entries, and the compliance report applies them, failing on one that excuses nothing just the
 * same once everything it could excuse was looked up.
 *
 * <p>An entry for a system package excuses only a finding whose time to await a release of the base with the fix is
 * over. Once a release ships the fix, the entry excuses nothing, so it never keeps a project from the repair.
 *
 * @param module  the module's id
 * @param entries the entries of one of the two kinds that are still in force
 */
record PackageExceptions(String module, List<SuppressionEntry> entries) {

    private static final String SCANNED = "project-suppressions-";
    private static final String XML = ".xml";

    PackageExceptions {
        entries = List.copyOf(entries);
    }

    /**
     * A module's suppression documents as Dependency-Check reads them.
     *
     * @param declared  the comma-separated documents the module declares, if any
     * @param basedir   the module's directory, which a relative document is resolved against
     * @param directory the directory a document without these entries is written into
     * @return the documents Dependency-Check reads, comma-separated: each as declared, or without the entries that name
     *         a runtime or a system package when it holds any
     */
    static String scanned(@Nullable String declared, Path basedir, Path directory) {
        List<Path> documents = CommaList.entries(declared).stream().map(basedir::resolve).toList();
        return IntStream.range(0, documents.size())
            .mapToObj(index -> scanned(documents.get(index), directory, index + XML).toString())
            .collect(Collectors.joining(","));
    }

    private static Path scanned(Path document, Path directory, String name) {
        if (!Files.isRegularFile(document) || !holdsUnscanned(document)) {
            return document;
        }
        return write(
            directory.resolve(SCANNED + name), new PackageSuppressions(document).without(PackageExceptions::unscanned)
        );
    }

    private static boolean holdsUnscanned(Path document) {
        return new PackageSuppressions(document).entries().stream().anyMatch(PackageExceptions::unscanned);
    }

    /**
     * Reads the entries of a module's suppression documents that name a runtime and are still in force.
     *
     * @param project the module
     * @return the entries, none when the module keeps no document
     */
    static PackageExceptions runtimes(MavenProject project) {
        return of(project, RuntimeQueries::runtime);
    }

    /**
     * Reads the entries of a module's suppression documents that name a system package and are still in force.
     *
     * @param project the module
     * @return the entries, none when the module keeps no document
     */
    static PackageExceptions system(MavenProject project) {
        return of(project, ReportImagePackage::systemPackage);
    }

    private static PackageExceptions of(MavenProject project, Predicate<String> kind) {
        Path basedir = project.getBasedir().toPath();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        return new PackageExceptions(
            project.getId(),
            CommaList.entries(project.getProperties().getProperty("airness.dependency-check.suppression.file")).stream()
                .map(basedir::resolve).filter(Files::isRegularFile)
                .flatMap(document -> new PackageSuppressions(document).inForce(today).stream())
                .filter(entry -> entry.packageUrl().filter(kind).isPresent()).toList()
        );
    }

    /**
     * The findings no node project's allowlist answers for, as reported: those of the module's own images, and those of
     * the toolchain's JDK and Maven where the module lists them.
     *
     * <p>The exceptions of the two stand in the document of one module, whichever modules a build selects. Where that
     * module is not the one they are listed under, as in a build of selected modules, its entries excuse their
     * findings,
     * and none of them is judged unused, since the rest of what they could excuse was not looked up.
     *
     * @param project the module
     * @param images  what its own images hold
     * @param tools   the findings of the JDK and Maven, none where another module lists them
     * @param answers the module whose documents answer for the two
     * @return the findings, those of the images first
     * @throws IllegalStateException when an entry excuses nothing once every image of the module was listed
     */
    static List<ReportAdvisory> judged(
        MavenProject project, ImageReportInputs.Own images, List<OsvAdvisory> tools, MavenProject answers
    ) {
        PackageExceptions own = runtimes(project);
        if (project.getId().equals(answers.getId())) {
            return own.apply(Stream.concat(images.findings().stream(), tools.stream()).toList(), images.listed());
        }
        return Stream.concat(
            own.apply(images.findings(), images.listed()).stream(), runtimes(answers).apply(tools, false).stream()
        ).toList();
    }

    /**
     * The findings as reported, each an entry names with the entry's account.
     *
     * @param findings the findings, among them findings no entry can name
     * @param complete whether the findings are everything an entry could excuse, so one that excuses none is unused
     * @return the findings, in their order
     * @throws IllegalStateException when the findings are complete and an entry excuses none of them
     */
    List<ReportAdvisory> apply(List<OsvAdvisory> findings, boolean complete) {
        List<String> unused = this.entries.stream().filter(_ -> complete)
            .filter(entry -> findings.stream().noneMatch(finding -> excuses(entry, finding)))
            .map(entry -> entry.packageUrl().orElse("") + ' ' + entry.advisories()).toList();
        if (!unused.isEmpty()) {
            throw new IllegalStateException(
                this.module
                    + ": unused entries of its Dependency-Check suppression document, which excuse no finding of"
                    + " the toolchain's JDK or Maven, of a runtime its images hold, or of a system package of an"
                    + " image whose base is overdue with the fix; remove each: " + unused
            );
        }
        return findings.stream().map(this::mitigated).toList();
    }

    private ReportAdvisory mitigated(OsvAdvisory finding) {
        ReportAdvisory advisory = finding.advisory();
        Optional<ReportMitigation> mitigation = this.entries.stream().filter(entry -> excuses(entry, finding))
            .findFirst().map(entry -> ReportMitigation.of(entry.notes(), false));
        return mitigation.isEmpty() ? advisory
            : new ReportAdvisory(
                advisory.identity(), advisory.severity(), advisory.artifact(), advisory.modules(),
                advisory.description(), mitigation, advisory.aliases()
            );
    }

    private static boolean unscanned(SuppressionEntry entry) {
        return entry.packageUrl().filter(
            purl -> RuntimeQueries.runtime(purl) || ReportImagePackage.systemPackage(purl)
        ).isPresent();
    }

    private static boolean excuses(SuppressionEntry entry, OsvAdvisory finding) {
        return entry.excuses(finding.advisory().artifact(), finding.advisory().identity(), finding.identifiers());
    }

    private static Path write(Path file, String document) {
        try {
            return Files.writeString(file, document);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write " + file, exception);
        }
    }
}

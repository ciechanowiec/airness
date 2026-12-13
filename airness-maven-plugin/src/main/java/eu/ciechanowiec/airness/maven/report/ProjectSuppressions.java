package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.report.PackageSuppressions;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.CommaList;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The suppression documents Dependency-Check reads for a module: those the project's setting names, except that the
 * document at the repository root is read as a copy without the entries that excuse a finding of the dev container.
 *
 * <p>Dependency-Check never reads the dev container, so it would count such an entry as one that suppresses nothing
 * and fail the build on it. The closing step of Extended verification judges those entries instead, against the
 * dev container's findings.
 *
 * @param root             the repository root
 * @param build            the module's build directory, where the copy is written
 * @param containerEntries picks the entries of the dev container, asked only when the root document is copied
 */
record ProjectSuppressions(Path root, Path build, Supplier<Predicate<SuppressionEntry>> containerEntries) {

    private static final String COPY = "dependency-check-suppressions.xml";

    /**
     * The documents Dependency-Check reads for a module, writing the copy of the document at the repository root
     * when the setting names it.
     *
     * @param declared the comma-separated value of the setting, if any
     * @param module   the module directory, against which a relative entry is resolved
     * @return the documents, comma-separated, as the setting names them but for the copy
     * @throws UncheckedIOException when the copy cannot be written
     */
    String read(@Nullable String declared, Path module) {
        return CommaList.entries(declared).stream().map(entry -> this.named(entry, module.resolve(entry).normalize()))
            .collect(Collectors.joining(","));
    }

    private String named(String entry, Path named) {
        if (!this.rootDocument(named)) {
            return entry;
        }
        Path directory = this.build.resolve("airness");
        Path copy = directory.resolve(COPY);
        try {
            Files.createDirectories(directory);
            Files.writeString(copy, new PackageSuppressions(named).without(this.containerEntries.get()));
        } catch (IOException exception) {
            throw new UncheckedIOException("The copy of " + named + " cannot be written", exception);
        }
        return copy.toString();
    }

    private boolean rootDocument(Path named) {
        Path document = this.root.resolve(DevContainerReport.DOCUMENT);
        boolean both = Files.isRegularFile(named) && Files.isRegularFile(document);
        return both && Repository.real(named).equals(Repository.real(document));
    }
}

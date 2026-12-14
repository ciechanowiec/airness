package eu.ciechanowiec.airness.governance.indentation;

import eu.ciechanowiec.airness.governance.AuthoredFiles;
import eu.ciechanowiec.airness.governance.Findings;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.ec4j.core.Resource.Charsets;
import org.ec4j.core.ResourceProperties;
import org.ec4j.core.model.PropertyType;
import org.ec4j.lint.api.Linter;
import org.ec4j.lint.api.Logger;
import org.ec4j.lint.api.PathSet;
import org.ec4j.lint.api.Resource;
import org.ec4j.lint.api.Violation;
import org.ec4j.lint.api.ViolationCollector;
import org.ec4j.linters.TextLinter;

/**
 * Every committable text file keeps the line endings, the final newline and the trailing whitespace the
 * {@code .editorconfig} it answers to declares.
 *
 * <p>The files read are the committable ones, apart from those a generator owns and those a file role exempts,
 * which is the set every other check of the tree reads. They are listed by git rather than found by walking the
 * directories, so an ignored directory is never entered, however large it is and whatever links lie inside it.
 *
 * <p>The judgement itself is the reference text linter's, run as its Maven plugin ran it: each file is read in the
 * charset its sections declare, and the linter reports what departs from those sections. A file no section matches
 * has nothing to answer to and passes. A tree in which no file has a section to answer to is reported, because
 * there every file passes and no verdict was reached.
 *
 * <p>The reference XML linter is not run. It is built on a parser generator whose runtime it pins to a release that
 * later releases cannot load, and the analyzers this harness runs need one of those. {@link IndentationCheck}
 * measures the nesting of XML instead.
 */
public final class EditorconfigCheck {

    private static final String VIOLATIONS
        = "Files that depart from the .editorconfig they answer to (repair each place named, which ends with the "
            + "property it breaks)";
    private static final String UNMATCHED
        = "No .editorconfig section applies to any committable file, so no file was held to one (keep the "
            + "managed .editorconfig at the repository root)";
    private static final String DEFAULT_CHARSET = "utf-8";
    private static final char SEPARATOR = '/';
    private static final List<Linter> LINTERS = List.of(new TextLinter());

    private final Path root;
    private final AuthoredFiles files;
    private final List<Path> selected;
    private final EditorconfigLookup lookup;

    /**
     * Selects the files to read, leaving out those a generator owns, those a file role exempts, and every
     * symbolic link, whose committed content is only the path it names: a link to a directory has no lines to
     * judge, and a file it names is read under its own path.
     *
     * @param root      the working tree root
     * @param generated repository-relative globs of the files a generator owns
     * @param exempt    whether a file role exempts a path, asked of the path from the working tree root written
     *                  with forward slashes
     */
    public EditorconfigCheck(Path root, Collection<String> generated, Predicate<String> exempt) {
        this.root = root;
        this.files = AuthoredFiles.of(root, generated);
        this.selected = this.files.authored().stream()
            .filter(file -> !Files.isSymbolicLink(file))
            .filter(file -> !exempt.test(this.root.relativize(file).toString().replace(File.separatorChar, SEPARATOR)))
            .toList();
        this.lookup = new EditorconfigLookup(root);
    }

    /**
     * How many committable files a generator owns, which the check left unread.
     *
     * @return the count
     */
    public long generated() {
        return this.files.generated();
    }

    /**
     * How many files the check reads, which a caller refuses when it is zero.
     *
     * @return the number of committable files in scope
     */
    public int scanned() {
        return this.selected.size();
    }

    /**
     * Every departure of every file, and whether any file had a section to answer to.
     *
     * @return two verdicts: the departures, and the tree that no section reached
     */
    public List<Findings> findings() {
        List<Optional<List<String>>> verdicts = this.selected.stream().map(this::lint).toList();
        List<String> violations = verdicts.stream().flatMap(Optional::stream).flatMap(List::stream).toList();
        boolean answered = this.selected.isEmpty() || verdicts.stream().anyMatch(Optional::isPresent);
        List<String> unmatched = answered ? List.of() : List.of(this.root.toString());
        return List.of(new Findings(VIOLATIONS, violations), new Findings(UNMATCHED, unmatched));
    }

    // The departures of one file, or nothing when no section of any .editorconfig matches it.
    private Optional<List<String>> lint(Path file) {
        ResourceProperties properties = this.lookup.properties(file);
        if (properties.getProperties().isEmpty()) {
            return Optional.empty();
        }
        Path relative = this.root.relativize(file);
        Charset charset = Charsets.forName(properties.getValue(PropertyType.charset, DEFAULT_CHARSET, true));
        Resource resource = new Resource(file, relative, charset);
        ViolationCollector collector = new ViolationCollector(false, "", Logger.NO_OP);
        LINTERS.stream()
            .filter(linter -> covers(linter, relative))
            .forEach(linter -> process(linter, resource, properties, collector));
        return Optional.of(
            collector.getViolations().values().stream().flatMap(List::stream).map(Violation::toString).toList()
        );
    }

    // Whether a linter reads a file, by the file patterns it declares for itself, as its Maven plugin decided.
    private static boolean covers(Linter linter, Path relative) {
        return PathSet.builder()
            .includes(linter.getDefaultIncludes())
            .excludes(linter.getDefaultExcludes())
            .build()
            .contains(relative);
    }

    private static void process(
        Linter linter, Resource resource, ResourceProperties properties, ViolationCollector collector
    ) {
        try {
            linter.process(resource, properties, collector);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not lint " + resource, exception);
        }
    }
}

package eu.ciechanowiec.airness.governance.content;

import eu.ciechanowiec.airness.governance.AuthoredFiles;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.stream.Stream;

/**
 * Every JSON and YAML file the repository carries reads as one unambiguous value: it parses, no object or mapping in
 * it gives a key twice, and every YAML alias names an anchor defined before it.
 *
 * <p>Nothing else in the build reads every one of these files, and the tool that does read one may do so only when
 * a workflow runs, a container starts or an editor opens the project, long after the change that broke it merged. A
 * key given twice is the quieter fault: it is valid to most parsers, which keep one of the values without a word.
 *
 * <p>A JSON file is read as strict JSON, except where the tool that reads it accepts comments and trailing commas,
 * as TypeScript, the development container tooling and the editor's workspace settings do, or where its suffix is
 * {@code .jsonc}. A YAML file may hold several documents and tags only its tool knows. A Helm chart template, a file
 * under the {@code templates} directory beside a {@code Chart.yaml}, is Go template text that becomes YAML only once
 * rendered, so it is left unread. The files read are the committable ones a generator does not own, decoded as UTF-8,
 * and a file that does not decode is left to the encoding check. A copy kept under another suffix, as a starter keeps
 * its files, is text here and is judged where it is written out under its own name.
 */
public final class DataFileCheck {

    private static final String JSON = "JSON files that do not parse, or give a key twice in one object, which most "
        + "readers resolve silently to one of the values (correct the syntax at the line named, or keep one of the "
        + "keys)";
    private static final String YAML = "YAML files that do not parse, give a key twice in one mapping, which most "
        + "readers resolve silently to one of the values, or name an alias no anchor defines (correct the syntax at "
        + "the line named, keep one of the keys, or define the anchor before its alias)";
    private static final List<String> JSON_SUFFIXES = List.of(".json", ".jsonc");
    private static final List<String> YAML_SUFFIXES = List.of(".yml", ".yaml");
    private static final String COMMENTED_SUFFIX = ".jsonc";
    private static final List<String> COMMENTED_PREFIXES = List.of("tsconfig.", "tsconfig-", "jsconfig.", "jsconfig-");
    private static final List<String> COMMENTED_NAMES = List.of("devcontainer.json", ".devcontainer.json");
    private static final String EDITOR_SETTINGS = ".vscode";
    private static final String CHART_TEMPLATES = "templates";
    private static final String CHART = "Chart.yaml";

    private final Path root;
    private final AuthoredFiles files;
    private final List<Path> json;
    private final List<Path> yaml;

    /**
     * Selects the JSON and YAML files to read, leaving out those a generator owns.
     *
     * @param root      the working tree root
     * @param generated repository-relative globs of the files a generator owns
     */
    public DataFileCheck(Path root, Collection<String> generated) {
        this.root = root;
        this.files = AuthoredFiles.of(root, generated);
        this.json = this.files.authored().stream().filter(file -> suffixed(file, JSON_SUFFIXES)).toList();
        this.yaml = this.files.authored().stream()
            .filter(file -> suffixed(file, YAML_SUFFIXES) && !chartTemplate(file))
            .toList();
    }

    /**
     * How many JSON and YAML files a generator owns, which the check left unread.
     *
     * @return the count among every generated file
     */
    public long generated() {
        return this.files.tracked().stream().filter(DataFileCheck::data).count()
            - this.files.authored().stream().filter(DataFileCheck::data).count();
    }

    /**
     * How many files the check reads.
     *
     * @return the JSON and YAML file count
     */
    public int scanned() {
        return this.json.size() + this.yaml.size();
    }

    /**
     * The JSON files and the YAML files that break the rule, each problem at its line.
     *
     * @return one verdict for JSON and one for YAML
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(JSON, this.offences(this.json, (file, text) -> JsonSyntax.problems(text, commented(file)))),
            new Findings(YAML, this.offences(this.yaml, (_, text) -> YamlSyntax.problems(text)))
        );
    }

    private List<String> offences(List<Path> selected, BiFunction<Path, String, List<Located<String>>> reader) {
        return selected.stream().flatMap(
            file -> Repository.readText(file).stream().flatMap(
                text -> reader.apply(file, text).stream()
                    .map(problem -> this.root.relativize(file) + ":" + problem.line() + ": " + problem.value())
            )
        ).toList();
    }

    /**
     * Whether the tool that reads a JSON file accepts comments and trailing commas in it.
     *
     * @param file the file
     * @return whether its name, suffix or directory marks such a tool
     */
    static boolean commented(Path file) {
        String name = name(file);
        boolean editor = Stream.ofNullable(file.getParent()).map(DataFileCheck::name).anyMatch(EDITOR_SETTINGS::equals);
        return name.endsWith(COMMENTED_SUFFIX) || COMMENTED_NAMES.contains(name) || editor
            || COMMENTED_PREFIXES.stream().anyMatch(name::startsWith);
    }

    /**
     * Whether a file lies in the templates of a Helm chart, which its renderer turns into YAML.
     *
     * @param file the file
     * @return whether a directory above it is named {@code templates} and has a {@code Chart.yaml} beside it
     */
    static boolean chartTemplate(Path file) {
        return Stream.iterate(file.getParent(), Objects::nonNull, Path::getParent)
            .anyMatch(
                directory -> CHART_TEMPLATES.equals(name(directory))
                    && Files.isRegularFile(directory.resolveSibling(CHART))
            );
    }

    private static boolean data(Path file) {
        return suffixed(file, JSON_SUFFIXES) || suffixed(file, YAML_SUFFIXES);
    }

    private static boolean suffixed(Path file, Collection<String> suffixes) {
        String name = name(file);
        return suffixes.stream().anyMatch(name::endsWith);
    }

    private static String name(Path file) {
        return Stream.ofNullable(file.getFileName()).map(Path::toString).findFirst().orElse("")
            .toLowerCase(Locale.ROOT);
    }
}

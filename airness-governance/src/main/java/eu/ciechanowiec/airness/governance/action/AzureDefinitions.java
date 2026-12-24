package eu.ciechanowiec.airness.governance.action;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Quotes;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.YamlText;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The Azure Pipelines definitions of a repository: the pipelines, the templates they include, and the templates they
 * name that the repository does not hold.
 *
 * <p>Azure DevOps reads a pipeline from whatever file it was told to, so the name is what identifies one here:
 * {@code azure-pipelines.yml}, and any name that carries on from it, such as {@code azure-pipelines-deploy.yml}. A
 * template has no name of its own. It is found by following each key that includes one, from the file that writes it
 * or, for a path that starts with a slash, from the root, as Azure DevOps does, and every YAML file under a
 * {@code .azure-pipelines} directory is one as well. A template of another repository, named after an at sign, and one
 * an expression chooses are passed over, because neither is a file this repository decides.
 *
 * @param pipelines the pipelines no other definition includes
 * @param templates the templates, among them a file with the name of a pipeline that another definition includes
 * @param missing   where a definition names a template the repository does not hold, as {@code file:line: template}
 */
public record AzureDefinitions(List<Path> pipelines, List<Path> templates, List<String> missing) {

    private static final Pattern PIPELINE = Pattern.compile("^azure-pipelines(?:[.-].+)?\\.ya?ml$");
    private static final Pattern YAML = Pattern.compile("^.+\\.ya?ml$");
    private static final Path TEMPLATES = Path.of(".azure-pipelines");
    private static final Pattern TEMPLATE = Pattern.compile(
        "(?:^[ \\t]*(?:-[ \\t]*)?|[{,][ \\t]*)template:[ \\t]*(?<value>\"[^\"]*\"|'[^']*'|[^\\s,}#]+)"
    );
    private static final Pattern CHOSEN = Pattern.compile("\\$[{(\\[]");
    private static final String SELF = "@self";
    private static final char ELSEWHERE = '@';

    /**
     * Copies every list, so the inventory cannot change after it was read.
     *
     * @param pipelines the pipelines
     * @param templates the templates
     * @param missing   the templates named and not held
     */
    public AzureDefinitions {
        pipelines = List.copyOf(pipelines);
        templates = List.copyOf(templates);
        missing = List.copyOf(missing);
    }

    /**
     * Finds the definitions of a working tree.
     *
     * @param root the working tree root
     * @return the definitions, each list in path order
     */
    public static AzureDefinitions read(Path root) {
        Set<Path> files = Repository.trackedFiles(root).stream()
            .filter(file -> YAML.matcher(name(file)).matches() && !Files.isSymbolicLink(file))
            .map(Path::normalize)
            .collect(Collectors.toCollection(TreeSet::new));
        Set<Path> named = files.stream().filter(file -> PIPELINE.matcher(name(file)).matches())
            .collect(Collectors.toCollection(TreeSet::new));
        Set<Path> kept = files.stream().filter(file -> stored(root.relativize(file)))
            .collect(Collectors.toCollection(TreeSet::new));
        Set<Path> included = new TreeSet<>(kept);
        Set<String> missing = new LinkedHashSet<>();
        Deque<Path> remaining = new ArrayDeque<>(Stream.concat(named.stream(), kept.stream()).distinct().toList());
        Set<Path> followed = new TreeSet<>();
        while (!remaining.isEmpty()) {
            Path file = remaining.removeFirst();
            if (followed.add(file)) {
                List<Located<Path>> references = references(root, file);
                List<Path> held = references.stream().map(Located::value).filter(files::contains).toList();
                included.addAll(held);
                remaining.addAll(held);
                missing.addAll(absent(root, file, references, files));
            }
        }
        return new AzureDefinitions(
            named.stream().filter(file -> !included.contains(file)).toList(), List.copyOf(included),
            missing.stream().sorted().toList()
        );
    }

    /**
     * Every definition, the pipelines first.
     *
     * @return the pipelines and the templates
     */
    public List<Path> files() {
        return Stream.of(this.pipelines, this.templates).flatMap(Collection::stream).toList();
    }

    private static List<String> absent(
        Path root, Path file, Collection<Located<Path>> references, Set<Path> files
    ) {
        return references.stream().filter(reference -> !files.contains(reference.value())).map(
            reference -> "%s:%d: names the template %s, which the repository does not hold".formatted(
                root.relativize(file), reference.line(),
                reference.value().startsWith(root) ? root.relativize(reference.value()) : reference.value()
            )
        ).toList();
    }

    private static List<Located<Path>> references(Path root, Path file) {
        List<String> lines = Repository.readText(file).orElse("").lines().toList();
        return IntStream.range(0, lines.size()).boxed().flatMap(
            index -> template(lines.get(index)).flatMap(value -> location(root, file, value))
                .map(path -> new Located<>(index + 1, path)).stream()
        ).toList();
    }

    private static Optional<String> template(String line) {
        return Optional.of(TEMPLATE.matcher(YamlText.beforeComment(line)))
            .filter(Matcher::find)
            .map(matcher -> Quotes.stripped(matcher.group("value")));
    }

    // A path names a file of this repository unless it names another repository or an expression decides it.
    private static Optional<Path> location(Path root, Path file, String value) {
        return Optional.of(value.endsWith(SELF) ? value.substring(0, value.length() - SELF.length()) : value)
            .filter(named -> named.indexOf(ELSEWHERE) < 0)
            .filter(named -> !CHOSEN.matcher(named).find())
            .filter(named -> YAML.matcher(named).matches())
            .map(named -> named.startsWith("/") ? root.resolve(named.substring(1)) : file.resolveSibling(named))
            .map(Path::normalize);
    }

    private static boolean stored(Path relative) {
        return Stream.iterate(relative.getParent(), Objects::nonNull, Path::getParent)
            .anyMatch(parent -> TEMPLATES.equals(parent.getFileName()));
    }

    private static String name(Path file) {
        return Optional.ofNullable(file.getFileName()).map(Path::toString).orElse("");
    }
}

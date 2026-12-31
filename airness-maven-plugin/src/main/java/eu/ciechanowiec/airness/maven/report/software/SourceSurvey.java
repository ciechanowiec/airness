package eu.ciechanowiec.airness.maven.report.software;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.software.SoftwareSource;
import eu.ciechanowiec.airness.governance.software.SourceArea;
import eu.ciechanowiec.airness.maven.scanner.CheckovInputs;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Measures the source code Git tracks and finds out what its configuration files configure.
 *
 * @param root      the repository
 * @param generated what a generator writes, as paths and globs within the repository
 */
record SourceSurvey(Path root, List<PathMatcher> generated) {

    private static final String IMAGES = "container images";
    private static final String ENVIRONMENT = "the development environment";
    private static final String PIPELINES = "build pipelines";
    private static final Set<String> LOCK_FILES = Set.of("pnpm-lock.yaml", "package-lock.json", "yarn.lock");
    private static final Set<String> TEST_FOLDERS = Set.of("test", "tests");
    private static final Pattern TEST_FILE = Pattern.compile(".+\\.(?:test|spec|stories)\\..+");
    private static final Pattern CODE = Pattern.compile(".+\\.(?:java|kt|[cm]?[jt]sx?|css|scss|html|py|sh)");
    private static final Pattern TEXT = Pattern.compile(".+\\.(?:adoc|md)");
    private static final Path DEVELOPMENT = Path.of(".devcontainer", "Dockerfile");
    private static final String INFRASTRUCTURE = "infrastructure";
    // What Checkov reads, by the framework it reads it with, in the words of the report. Any other framework describes
    // infrastructure.
    private static final Map<String, String> CONFIGURED = Map.of(
        "dockerfile", IMAGES, "github_actions", PIPELINES, "azure_pipelines", PIPELINES, "gitlab_ci",
        PIPELINES, "circleci_pipelines", PIPELINES, "bitbucket_pipelines", PIPELINES
    );
    private static final List<String> ORDER = List.of(
        IMAGES, ENVIRONMENT, PIPELINES, INFRASTRUCTURE
    );

    SourceSurvey {
        generated = List.copyOf(generated);
    }

    static SourceSurvey of(Path root, Collection<String> generated) {
        return new SourceSurvey(
            root, generated.stream().map(path -> FileSystems.getDefault().getPathMatcher("glob:" + path)).toList()
        );
    }

    /**
     * Measures the source code.
     *
     * @param commit  the Git commit
     * @param changed whether the source code holds changes that aren't part of it
     * @return the facts of the report
     */
    SoftwareSource read(String commit, boolean changed) {
        List<Path> files = Repository.trackedFiles(this.root).stream()
            .filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).toList();
        Map<SourceArea, Integer> lines = files.stream().collect(
            Collectors.groupingBy(file -> this.area(this.relative(file)), Collectors.summingInt(SourceSurvey::lines))
        );
        Set<String> configured = files.stream().filter(CheckovInputs::candidate)
            .flatMap(file -> this.configured(file).stream()).collect(Collectors.toUnmodifiableSet());
        return new SoftwareSource(
            commit, changed, files.size(), lines, ORDER.stream().filter(configured::contains).toList()
        );
    }

    private Optional<String> configured(Path file) {
        Path path = this.relative(file);
        if (DEVELOPMENT.equals(path)) {
            return Optional.of(ENVIRONMENT);
        }
        return Repository.readText(file).map(text -> CheckovInputs.required(path, text))
            .filter(framework -> !framework.isEmpty())
            .map(framework -> CONFIGURED.getOrDefault(framework, INFRASTRUCTURE));
    }

    // The first rule that fits decides, so a generated test is a generated file.
    private SourceArea area(Path file) {
        String name = String.valueOf(file.getFileName());
        Set<String> folders = Set.copyOf(List.of(written(file).split("/", -1)));
        boolean lock = LOCK_FILES.contains(name);
        boolean written = lock || this.generated.stream().anyMatch(matcher -> matcher.matches(file));
        boolean test = TEST_FILE.matcher(name).matches() || !Collections.disjoint(folders, TEST_FOLDERS);
        return Stream.of(
            Map.entry(written, SourceArea.GENERATED), Map.entry(test, SourceArea.TESTS),
            Map.entry(folders.contains("src"), SourceArea.APPLICATION),
            Map.entry(CODE.matcher(name).matches(), SourceArea.SCRIPTS),
            Map.entry(TEXT.matcher(name).matches(), SourceArea.DOCUMENTATION)
        ).filter(Map.Entry::getKey).map(Map.Entry::getValue).findFirst().orElse(SourceArea.CONFIGURATION);
    }

    private static int lines(Path file) {
        return Repository.readText(file).map(text -> text.lines().filter(line -> !line.isBlank()).count())
            .map(Math::toIntExact).orElse(0);
    }

    private Path relative(Path file) {
        return this.root.relativize(file);
    }

    private static String written(Path path) {
        return path.toString().replace('\\', '/');
    }
}

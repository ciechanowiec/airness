package eu.ciechanowiec.airness.maven.jq;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.jq.JqFunction;
import eu.ciechanowiec.airness.governance.jq.JqFunctions;
import eu.ciechanowiec.airness.governance.jq.JqRemovals;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * The jq modules of a repository and the tests that cover them.
 *
 * <p>A module is a {@code .jq} file, which holds functions and no program of its own, so a test can include it. A test
 * file is a {@code .jqtest} file in jq's own format. Both find a module by its name alone, in whichever directory it
 * lies, so no two modules share one.
 *
 * <p>A function is covered when a test fails once the function does nothing but fail, once it gives nothing, or once it
 * gives a text of its own. The first is not asked alone, because a test can expect a failure or no output, as it does
 * of a function that ends jq. jq drops a function no program calls before it
 * resolves the names in it, so only a covered function is one whose every name jq has resolved.
 *
 * @param root    the working tree root
 * @param modules the modules, in path order
 * @param tests   the test files, in path order
 * @param data    the JSON files, which a module or a test can import
 */
record JqFiles(Path root, List<Path> modules, List<Path> tests, List<Path> data) {

    private static final String MODULE = ".jq";
    // A filter answers in milliseconds, so a run this long is one that never ends.
    private static final Duration LIMIT = Duration.ofMinutes(1);
    // A function that lost the condition that ends it calls itself until jq is stopped, and fills the memory meanwhile.
    private static final Duration CHANGED_LIMIT = Duration.ofSeconds(5);
    private static final Set<String> TESTING = Set.of("test", "tests");
    private static final List<String> FAULTS = List.of("error(\"airness\")", "empty", "\"airness\"");

    /**
     * Copies every list, so the files cannot change after they were found.
     *
     * @param root    the working tree root
     * @param modules the modules
     * @param tests   the test files
     * @param data    the JSON files
     */
    JqFiles {
        modules = List.copyOf(modules);
        tests = List.copyOf(tests);
        data = List.copyOf(data);
    }

    /**
     * Finds the files of a working tree. A symbolic link is passed over, since what it leads to is found as itself.
     *
     * @param root the working tree root
     * @return the files
     */
    static JqFiles of(Path root) {
        List<Path> files = Repository.trackedFiles(root).stream().filter(file -> !Files.isSymbolicLink(file)).sorted()
            .toList();
        return new JqFiles(root, ending(files, MODULE), ending(files, ".jqtest"), ending(files, ".json"));
    }

    /**
     * Whether the repository holds a file jq runs on.
     *
     * @return whether it holds a module or a test
     */
    boolean present() {
        return !(this.modules.isEmpty() && this.tests.isEmpty());
    }

    /**
     * The verdicts on the files. Coverage is judged only once every module compiles and every test passes, because a
     * test that fails anyway proves nothing about the function broken under it.
     *
     * @return one verdict per rule
     */
    List<Findings> findings() {
        Findings names = new Findings("jq modules that share a name, so rename one", this.shared());
        boolean judged = names.clean() && this.present();
        return judged ? Stream.concat(Stream.of(names), this.verdicts().stream()).toList() : List.of(names);
    }

    private List<Findings> verdicts() {
        try (JqWorkspace workspace = JqWorkspace.of(this, LIMIT)) {
            Findings compiled = new Findings(
                "jq modules jq does not compile (a .jq file holds functions alone, and a caller includes it)",
                this.modules.stream().flatMap(module -> workspace.compile(module).stream()).toList()
            );
            Findings passed = new Findings(
                "jq tests that fail", this.tests.stream().flatMap(test -> workspace.test(test).stream()).toList()
            );
            Findings covered = new Findings(
                "jq functions no test covers (add a test to a .jqtest file that fails when the function does)",
                compiled.clean() && passed.clean() ? this.uncovered(workspace) : List.of()
            );
            return List.of(compiled, passed, covered);
        }
    }

    /**
     * The conditions and listed values of the modules that no test notices missing. They are judged only once every
     * module compiles and every test passes within the time a changed module gets. A module in a directory of tests is
     * left out, because what it asserts holds in every test that passes.
     *
     * @return one verdict per rule, none without a module
     */
    List<Findings> conditions() {
        if (this.modules.isEmpty() || !this.shared().isEmpty()) {
            return List.of();
        }
        try (JqWorkspace workspace = JqWorkspace.of(this, CHANGED_LIMIT)) {
            List<String> broken = Stream.concat(
                this.modules.stream().flatMap(module -> workspace.compile(module).stream()),
                this.tests.stream().flatMap(test -> workspace.test(test).stream())
            ).toList();
            List<String> unnoticed = broken.isEmpty()
                ? this.modules.stream().filter(module -> !this.testing(module))
                    .flatMap(module -> this.unnoticed(workspace, module)).toList()
                : List.of();
            return List.of(
                new Findings("jq modules and tests that fail, so what the tests cover is unknown", broken),
                new Findings(
                    "jq conditions and listed values no test covers (for each, add a test that fails with the change it"
                        + " names, or make the change, since nothing needs the part it takes away)",
                    unnoticed
                )
            );
        }
    }

    private boolean testing(Path module) {
        return StreamSupport.stream(this.root.relativize(module.getParent()).spliterator(), false)
            .map(Path::toString).anyMatch(TESTING::contains);
    }

    private Stream<String> unnoticed(JqWorkspace workspace, Path module) {
        String text = Repository.read(module);
        List<Path> nearest = this.nearest(module);
        return JqRemovals.of(text).stream()
            .filter(removal -> !workspace.fails(module, removal.applied(text), nearest))
            .map(removal -> this.relative(module) + ':' + removal.line() + ": every test passes " + removal.what());
    }

    /**
     * The directories jq searches for a module: each that holds a module or a test, and the working tree root.
     *
     * @return the directories, relative to the working tree root
     */
    List<Path> searched() {
        return Stream.concat(
            Stream.concat(this.modules.stream(), this.tests.stream()).map(Path::getParent), Stream.of(this.root)
        ).distinct().map(this.root::relativize).toList();
    }

    /**
     * A file as a finding names it.
     *
     * @param file the file
     * @return its path from the working tree root
     */
    String relative(Path file) {
        return this.root.relativize(file).toString();
    }

    /**
     * The name a caller includes a module by.
     *
     * @param module the module
     * @return its file name without the ending
     */
    static String name(Path module) {
        String file = String.valueOf(module.getFileName());
        return file.substring(0, file.length() - MODULE.length());
    }

    private List<String> uncovered(JqWorkspace workspace) {
        return this.modules.stream().flatMap(module -> this.uncovered(workspace, module)).toList();
    }

    private Stream<String> uncovered(JqWorkspace workspace, Path module) {
        String text = Repository.read(module);
        List<Path> nearest = this.nearest(module);
        Predicate<JqFunction> covered = function -> FAULTS.stream().map(fault -> function.replaced(text, fault))
            .anyMatch(broken -> workspace.fails(module, broken, nearest));
        return JqFunctions.of(text).stream().filter(Predicate.not(covered))
            .map(function -> this.named(module, function));
    }

    private String named(Path module, JqFunction function) {
        return this.relative(module) + ':' + function.line() + ": " + function.signature();
    }

    // The test files, those that name the module first, because one of them most likely covers its functions.
    private List<Path> nearest(Path module) {
        String name = name(module);
        return this.tests.stream()
            .sorted(Comparator.comparing(test -> !Repository.read(test).contains(name))).toList();
    }

    private List<String> shared() {
        Map<String, List<String>> named = this.modules.stream().collect(
            Collectors.groupingBy(JqFiles::name, TreeMap::new, Collectors.mapping(this::relative, Collectors.toList()))
        );
        return named.values().stream().filter(files -> files.size() > 1).map(files -> String.join(", ", files))
            .toList();
    }

    private static List<Path> ending(List<Path> files, String suffix) {
        return files.stream().filter(file -> String.valueOf(file.getFileName()).endsWith(suffix)).toList();
    }
}

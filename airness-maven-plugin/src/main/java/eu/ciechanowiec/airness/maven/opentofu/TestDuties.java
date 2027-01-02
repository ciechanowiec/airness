package eu.ciechanowiec.airness.maven.opentofu;

import eu.ciechanowiec.airness.governance.scanner.OpentofuFiles;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the tests of a repository's OpenTofu configuration must prove. {@code tofu validate} reads no value a
 * {@code .tfvars} file gives and evaluates no condition, so a test plans every root module whole, every condition is
 * shown to refuse what it is there to refuse, and every other run checks something.
 *
 * @param root   the repository root
 * @param files  the committed regular files, absolute
 * @param roots  the root modules, relative to the repository root
 * @param suites the test files OpenTofu runs in each module, by the module, relative to the repository root
 */
public record TestDuties(Path root, List<Path> files, List<Path> roots, Map<Path, List<Path>> suites) {

    /**
     * Copies the collections, so the duties cannot change after they were read.
     *
     * @param root   the repository root
     * @param files  the committed regular files, absolute
     * @param roots  the root modules, relative to the repository root
     * @param suites the test files of each module
     */
    public TestDuties {
        files = List.copyOf(files);
        roots = List.copyOf(roots);
        suites = Map.copyOf(suites);
    }

    /**
     * What no test proves.
     *
     * @return one finding per root module, condition and run that fails a duty, in path order
     */
    public List<String> findings() {
        List<TestRun> runs = this.suites.entrySet().stream().flatMap(
            suite -> suite.getValue().stream().flatMap(file -> TestRun.of(this.directory(suite.getKey()), file))
        ).toList();
        Set<TestRun> whole = runs.stream().filter(this::whole).collect(Collectors.toUnmodifiableSet());
        return Stream.of(this.unplanned(whole), this.unproven(runs), this.idle(runs, whole))
            .flatMap(findings -> findings).sorted().toList();
    }

    private Stream<String> unplanned(Collection<TestRun> whole) {
        Set<Path> planned = whole.stream().map(TestRun::tested).collect(Collectors.toUnmodifiableSet());
        return this.roots.stream().filter(module -> !planned.contains(this.directory(module))).map(
            module -> (module.toString().isEmpty() ? "." : module) + ": no test plans this root module whole; add a run"
                + " block with command = plan that names no module, target or expect_failures, overrides no module, and"
                + " leaves the values of the committed .tfvars files as they are" + this.offline(module)
        );
    }

    private String offline(Path module) {
        String providers = this.aws(this.directory(module)).stream().sorted()
            .map(alias -> alias.isEmpty() ? "provider \"aws\"" : "provider \"aws\" with alias = \"" + alias + '"')
            .collect(Collectors.joining(" and "));
        return providers.isEmpty() ? ""
            : ". Plan it with the real AWS provider: its test file holds no mock_provider \"aws\", declares "
                + providers
                + ", each with access_key and secret_key = \"none\", skip_credentials_validation,"
                + " skip_metadata_api_check and skip_requesting_account_id = true, a region, max_retries = 1"
                + " and nothing else, and answers the data sources that ask AWS with override_data";
    }

    private Set<String> aws(Path module) {
        return OfflineAws.needed(
            module, this.files.stream().filter(OpentofuFiles::configuration).filter(file -> parent(file).equals(module))
                .toList()
        );
    }

    // One finding for each address, because expect_failures names what carries a condition and not the condition.
    private Stream<String> unproven(Collection<TestRun> runs) {
        Set<String> seen = new HashSet<>();
        return this.files.stream().filter(OpentofuFiles::configuration).sorted()
            .flatMap(file -> Condition.of(parent(file), file))
            .filter(condition -> !condition.proven(runs))
            .filter(condition -> seen.add(condition.module() + " " + condition.address()))
            .map(
                condition -> this.place(condition.file(), condition.line()) + ": no test makes the " + condition.named()
                    + " fail; add a run block that breaks it, in a test of this module, with expect_failures = ["
                    + condition.address() + "]"
            );
    }

    private Stream<String> idle(Collection<TestRun> runs, Collection<TestRun> whole) {
        return runs.stream().filter(run -> !run.proves() && !whole.contains(run) && !run.prepares()).map(
            run -> this.place(run.file(), run.block().line()) + ": the run " + run.name() + " proves nothing; give it"
                + " an assert block or expect_failures"
        );
    }

    // The values of a tests directory replace those of the module, so a file there may not set the same variable.
    private boolean whole(TestRun run) {
        Set<String> committed = this.assigned(run.tested());
        return this.roots.contains(this.root.relativize(run.tested())) && run.whole(committed)
            && OfflineAws.planned(run.source(), this.aws(run.tested()))
            && this.assigned(run.tested().resolve("tests")).stream().noneMatch(committed::contains);
    }

    private Set<String> assigned(Path module) {
        return AssignedVariables.of(module, this.files);
    }

    private Path directory(Path module) {
        return this.root.resolve(module).normalize();
    }

    private String place(Path file, int line) {
        String path = this.root.relativize(file).toString();
        return line == 0 ? path : path + ':' + line;
    }

    // The files are absolute, so each lies in a directory.
    private static Path parent(Path file) {
        return Objects.requireNonNull(file.getParent(), "An absolute file lies in a directory");
    }
}

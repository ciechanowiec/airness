package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.scanner.OpentofuFiles;
import eu.ciechanowiec.airness.maven.opentofu.CalledModules;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The committed OpenTofu configuration of a repository: whether there is any, what it may not contain, and which
 * directories are root modules.
 *
 * <p>A root module is a directory of {@code .tf} or {@code .tf.json} files that no other module calls by a local
 * {@code source}. A called module is validated through its caller, since on its own it may lack the provider
 * configuration its caller passes in. A test file runs in the module whose directory it lies in, or whose
 * {@code tests} directory does. A module only a test calls is no root module either, unless it holds a lock file of its
 * own, since a module made for a test runs under the lock file of the module tested.
 *
 * @param root  the repository root
 * @param files the committed regular files, absolute
 */
record OpentofuInputs(Path root, List<Path> files) {

    private static final String TERRAFORM_REGISTRY = "registry.terraform.io";
    private static final String TESTS = "tests";
    private static final Pattern TEST = Pattern.compile(".+\\.(?:tftest|tofutest)\\.(?:hcl|json)");
    private static final Pattern IGNORED_VERSION = Pattern.compile("(?m)^\\s*\"?required_version\"?\\s*[=:]");

    OpentofuInputs {
        files = List.copyOf(files);
    }

    /**
     * Whether the repository holds any OpenTofu configuration, including a refused {@code .tofu} file.
     *
     * @return whether the OpenTofu checks have anything to read
     */
    boolean present() {
        return this.files.stream().anyMatch(file -> OpentofuFiles.configuration(file) || tofu(file));
    }

    /**
     * What the configuration may not contain, checked without running OpenTofu.
     *
     * @return one problem per offending file, naming it
     */
    List<String> problems() {
        Stream<String> tofu = this.files.stream().filter(OpentofuInputs::tofu).map(
            file -> this.relative(file) + ": a .tofu file is read by OpenTofu alone and passed over by Checkov;"
                + " write the configuration as .tf"
        );
        Stream<String> registry = this.files.stream()
            .filter(file -> OpentofuFiles.configuration(file) || OpentofuFiles.lock(file))
            .filter(file -> text(file).contains(TERRAFORM_REGISTRY))
            .map(
                file -> this.relative(file) + ": names " + TERRAFORM_REGISTRY + ", the registry of Terraform, which"
                    + " HashiCorp relicensed to the Business Source License; name providers without a host so"
                    + " OpenTofu resolves them from registry.opentofu.org"
            );
        Stream<String> versions = this.files.stream().filter(OpentofuFiles::configuration)
            .filter(file -> IGNORED_VERSION.matcher(text(file)).find())
            .map(
                file -> this.relative(file) + ": OpenTofu ignores required_version in a .tf file, so it states a range"
                    + " nothing checks; write language { compatible_with { opentofu = \"<range>\" } }, which OpenTofu"
                    + " enforces"
            );
        return Stream.of(tofu, registry, versions).flatMap(Function.identity()).sorted().toList();
    }

    /**
     * The root modules, as paths relative to the repository root, the root itself being the empty path.
     *
     * @return the root modules in path order
     */
    List<Path> modules() {
        Set<Path> modules = this.configured();
        Set<Path> called = Stream.concat(
            this.files.stream().filter(OpentofuFiles::configuration)
                .flatMap(file -> CalledModules.of(file, directory(file))),
            this.files.stream().filter(OpentofuInputs::test)
                .flatMap(file -> CalledModules.of(file, this.tested(file))).filter(module -> !this.locked(module))
        ).collect(Collectors.toUnmodifiableSet());
        return modules.stream().filter(module -> !called.contains(module)).map(this.root::relativize).sorted()
            .toList();
    }

    /**
     * The modules that hold tests, as paths relative to the repository root.
     *
     * @return the modules in path order
     */
    List<Path> tested() {
        return this.suites().keySet().stream().sorted().toList();
    }

    // The module a test file runs in, and reads a local source from: the one around a tests directory, unless that
    // directory is a module itself.
    private Path tested(Path test) {
        Path directory = directory(test);
        boolean collected = TESTS.equals(name(directory)) && !this.configured().contains(directory);
        return collected ? directory.resolveSibling("") : directory;
    }

    /**
     * The test files OpenTofu runs in each module. It passes over a {@code .tftest} file beside a {@code .tofutest}
     * file of the same name.
     *
     * @return the absolute test files, by the module, relative to the repository root
     */
    Map<Path, List<Path>> suites() {
        return this.files.stream().filter(OpentofuInputs::test).filter(file -> !this.replaced(file))
            .collect(Collectors.groupingBy(file -> this.root.relativize(this.tested(file))));
    }

    private boolean replaced(Path test) {
        String name = name(test);
        String replacement = name.replaceFirst("\\.tftest(\\.(?:hcl|json))$", ".tofutest$1");
        return !replacement.equals(name) && this.files.contains(test.resolveSibling(replacement));
    }

    private boolean locked(Path module) {
        return this.files.stream().filter(OpentofuFiles::lock).map(OpentofuInputs::directory).anyMatch(module::equals);
    }

    private Set<Path> configured() {
        return this.files.stream().filter(OpentofuFiles::configuration).map(OpentofuInputs::directory)
            .collect(Collectors.toUnmodifiableSet());
    }

    // The files are absolute, so each lies in a directory.
    private static Path directory(Path file) {
        return Objects.requireNonNull(file.getParent(), "An absolute file lies in a directory");
    }

    private static boolean test(Path file) {
        return TEST.matcher(name(file)).matches();
    }

    private static boolean tofu(Path file) {
        String name = name(file);
        return name.endsWith(".tofu") || name.endsWith(".tofu.json");
    }

    private String relative(Path file) {
        return this.root.relativize(file).toString();
    }

    private static String name(Path file) {
        return Optional.ofNullable(file.getFileName()).map(Path::toString).orElse("");
    }

    private static String text(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read OpenTofu input " + file, exception);
        }
    }
}

package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.scanner.OpentofuFiles;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
 * {@code tests} directory does, and a module only a test calls is no root module either.
 *
 * @param root  the repository root
 * @param files the committed regular files, absolute
 */
record OpentofuInputs(Path root, List<Path> files) {

    private static final String LOCK = ".terraform.lock.hcl";
    private static final String TERRAFORM_REGISTRY = "registry.terraform.io";
    private static final String TESTS = "tests";
    private static final Pattern TEST = Pattern.compile(".+\\.(?:tftest|tofutest)\\.(?:hcl|json)");
    private static final Pattern IGNORED_VERSION = Pattern.compile("(?m)^\\s*\"?required_version\"?\\s*[=:]");
    private static final Pattern HCL_SOURCE = Pattern.compile("(?m)^\\s*source\\s*=\\s*\"(\\.{1,2}/[^\"]*)\"");
    private static final Pattern JSON_SOURCE = Pattern.compile("\"source\"\\s*:\\s*\"(\\.{1,2}/[^\"]*)\"");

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
            .filter(file -> OpentofuFiles.configuration(file) || LOCK.equals(name(file)))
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
            this.files.stream().filter(OpentofuFiles::configuration).flatMap(file -> calls(file, directory(file))),
            this.files.stream().filter(OpentofuInputs::test).flatMap(file -> calls(file, this.tested(file)))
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
        return this.files.stream().filter(OpentofuInputs::test).map(this::tested).distinct().map(this.root::relativize)
            .sorted().toList();
    }

    // The module a test file runs in: the one around a tests directory, unless that directory is a module itself.
    private Path tested(Path test) {
        Path directory = directory(test);
        boolean collected = TESTS.equals(name(directory)) && !this.configured().contains(directory);
        return collected ? directory.resolveSibling("") : directory;
    }

    private Set<Path> configured() {
        return this.files.stream().filter(OpentofuFiles::configuration).map(OpentofuInputs::directory)
            .collect(Collectors.toUnmodifiableSet());
    }

    // OpenTofu reads the source a test names from the module the test runs in, wherever the test file lies.
    private static Stream<Path> calls(Path file, Path module) {
        Pattern source = name(file).endsWith(".json") ? JSON_SOURCE : HCL_SOURCE;
        return source.matcher(text(file)).results()
            .map(match -> module.resolve(match.group(1)).normalize());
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

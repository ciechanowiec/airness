package eu.ciechanowiec.airness.maven.scanner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The committed OpenTofu configuration of a repository: whether there is any, what it may not contain, and which
 * directories are root modules.
 *
 * <p>A root module is a directory of {@code .tf} or {@code .tf.json} files that no other module calls by a local
 * {@code source}. A called module is validated through its caller, since on its own it may lack the provider
 * configuration its caller passes in.
 *
 * @param root  the repository root
 * @param files the committed regular files, absolute
 */
record OpentofuInputs(Path root, List<Path> files) {

    private static final String LOCK = ".terraform.lock.hcl";
    private static final String TERRAFORM_REGISTRY = "registry.terraform.io";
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
        return this.files.stream().anyMatch(file -> configuration(file) || tofu(file));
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
            .filter(file -> configuration(file) || LOCK.equals(name(file)))
            .filter(file -> text(file).contains(TERRAFORM_REGISTRY))
            .map(
                file -> this.relative(file) + ": names " + TERRAFORM_REGISTRY + ", the registry of Terraform, which"
                    + " HashiCorp relicensed to the Business Source License; name providers without a host so"
                    + " OpenTofu resolves them from registry.opentofu.org"
            );
        return Stream.concat(tofu, registry).sorted().toList();
    }

    /**
     * The root modules, as paths relative to the repository root, the root itself being the empty path.
     *
     * @return the root modules in path order
     */
    List<Path> modules() {
        Set<Path> modules = this.files.stream().filter(OpentofuInputs::configuration).map(Path::getParent)
            .collect(Collectors.toUnmodifiableSet());
        Set<Path> called = this.files.stream().filter(OpentofuInputs::configuration)
            .flatMap(OpentofuInputs::calls).collect(Collectors.toUnmodifiableSet());
        return modules.stream().filter(module -> !called.contains(module)).map(this.root::relativize).sorted()
            .toList();
    }

    private static Stream<Path> calls(Path file) {
        Pattern source = name(file).endsWith(".json") ? JSON_SOURCE : HCL_SOURCE;
        return source.matcher(text(file)).results()
            .map(match -> file.resolveSibling(match.group(1)).normalize());
    }

    private static boolean configuration(Path file) {
        String name = name(file);
        return name.endsWith(".tf") || name.endsWith(".tf.json");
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

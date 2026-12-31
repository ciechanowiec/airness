package eu.ciechanowiec.airness.maven.toolchain;

import static eu.ciechanowiec.airness.maven.image.DockerImages.DOCKER;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks the machine a build runs on for the release of each tool.
 *
 * <p>The JDK and Maven are the ones running the build, read from the build itself, so a {@code java} on the path
 * that the build does not run cannot stand in for the one it does. A Temurin build names itself in
 * {@code java.vendor.version}, and any other JDK is named by its vendor and runtime version, which no pin equals.
 * Every other tool is asked on the path, and its release is the first dotted number it prints.
 */
final class MachineProbe implements ToolProbe {

    private static final Pattern RELEASE = Pattern.compile("\\d+(?:\\.\\d+)+");
    private static final String TEMURIN = "Temurin-";
    private static final String VENDOR_VERSION = "java.vendor.version";
    private static final String MAVEN = "maven.version";
    private static final String VERSION = "version";
    private static final Map<String, List<String>> COMMANDS = Map.of(
        DOCKER, List.of(DOCKER, VERSION, "--format", "{{.Client.Version}}"),
        "compose", List.of(DOCKER, "compose", VERSION, "--short"),
        "buildx", List.of(DOCKER, "buildx", VERSION),
        "jq", List.of("jq", "--" + VERSION),
        "node", List.of("node", "--" + VERSION),
        "opentofu", List.of("tofu", VERSION),
        "pnpm", List.of("pnpm", "--" + VERSION)
    );
    private static final List<String> DAEMON = List.of(DOCKER, VERSION, "--format", "{{.Server.Version}}");

    private final Function<List<String>, ToolAnswer> run;
    private final Map<String, String> runtime;
    private final Map<String, String> environment;

    /**
     * A probe of the machine, whose environment names no directory.
     *
     * @param run     runs a command and gives its output, or why it gave none
     * @param runtime the system properties of the JVM running the build that name the JDK, and
     *                {@code maven.version}, the release of the Maven running it
     */
    MachineProbe(Function<List<String>, ToolAnswer> run, Map<String, String> runtime) {
        this(run, runtime, Map.of());
    }

    /**
     * A probe of the machine.
     *
     * @param run         runs a command and gives its output, or why it gave none
     * @param runtime     the system properties of the JVM running the build that name the JDK, and
     *                    {@code maven.version}, the release of the Maven running it
     * @param environment the environment the build runs in
     */
    MachineProbe(Function<List<String>, ToolAnswer> run, Map<String, String> runtime, Map<String, String> environment) {
        this.run = run;
        this.runtime = Map.copyOf(runtime);
        this.environment = Map.copyOf(environment);
    }

    /**
     * A probe of the machine running this JVM, under the given Maven release.
     *
     * @param run   runs a command and gives its output, or why it gave none
     * @param maven the release of the Maven running the build
     * @return the probe
     */
    static MachineProbe running(Function<List<String>, ToolAnswer> run, String maven) {
        return new MachineProbe(
            run, Map.of(
                VENDOR_VERSION, System.getProperty(VENDOR_VERSION, ""),
                "java.vendor", System.getProperty("java.vendor", ""),
                "java.runtime.version", System.getProperty("java.runtime.version", ""),
                MAVEN, maven
            ),
            System.getenv()
        );
    }

    @Override
    public ToolAnswer version(String tool) {
        return switch (tool) {
            case "jdk" -> ToolAnswer.named(this.jdk());
            case "maven" -> Optional.of(this.runtime.getOrDefault(MAVEN, "")).filter(release -> !release.isEmpty())
                .map(ToolAnswer::named).orElse(ToolAnswer.silent(""));
            default -> release(this.run.apply(command(tool)));
        };
    }

    @Override
    public ToolAnswer daemon() {
        return release(this.run.apply(DAEMON));
    }

    @Override
    public boolean holds(String variable, String entry) {
        return Optional.ofNullable(this.environment.get(variable)).filter(directory -> !directory.isEmpty())
            .map(directory -> Files.isDirectory(Path.of(directory, entry)))
            .orElse(false);
    }

    /**
     * The command that asks a tool for its release.
     *
     * @param tool the tool
     * @return the command
     * @throws IllegalStateException when Airness knows no way to ask the tool
     */
    static List<String> command(String tool) {
        return Optional.ofNullable(COMMANDS.get(tool)).orElseThrow(
            () -> new IllegalStateException("Airness knows no way to ask " + tool + " for its release")
        );
    }

    private String jdk() {
        String vendor = this.runtime.getOrDefault(VENDOR_VERSION, "");
        String other = this.runtime.getOrDefault("java.vendor", "") + ' '
            + this.runtime.getOrDefault("java.runtime.version", "");
        return vendor.startsWith(TEMURIN) ? vendor.substring(TEMURIN.length()) : other;
    }

    // The first dotted number of what the tool printed, which is how every tool asked here names its release.
    private static ToolAnswer release(ToolAnswer printed) {
        Matcher matcher = RELEASE.matcher(printed.release().orElse(""));
        boolean named = matcher.find();
        return named ? ToolAnswer.named(matcher.group()) : printed.release().map(
            output -> ToolAnswer.silent("it printed no release: " + output)
        ).orElse(printed);
    }
}

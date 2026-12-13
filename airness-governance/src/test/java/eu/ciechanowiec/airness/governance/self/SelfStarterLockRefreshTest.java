package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The lock refresh each starter binds at validate runs the pnpm the Airness toolchain puts on the path.
 *
 * <p>The toolchain installs pnpm before any build starts, so the refresh finds it on the path, and a build without
 * the toolchain stops at the refresh with the toolchain named. This runs the refresh a starter declares, with its
 * properties filled in, against a stand-in pnpm and a stand-in registry helper that records its arguments.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class SelfStarterLockRefreshTest {

    private static final String POM = "pom.xml.fixture";

    private static final String REGISTRY_ARGUMENTS = "registry.args";

    @Test
    void refreshesWithThePnpmOnThePath(@TempDir Path directory) {
        assertAll(starters().stream().map(starter -> () -> refreshesWithTheToolchain(starter, directory)));
    }

    @Test
    void stopsNamingTheToolchainWithoutAPnpmOnThePath(@TempDir Path directory) {
        assertAll(starters().stream().map(starter -> () -> stopsWithoutTheToolchain(starter, directory)));
    }

    @SneakyThrows
    private static void refreshesWithTheToolchain(String starter, Path directory) {
        Path tools = directory.resolve(starter).resolve("toolchain");
        executable(tools.resolve("pnpm"));
        String path = tools + ":" + Objects.requireNonNullElse(System.getenv("PATH"), "");
        String output = refresh(starter, directory.resolve(starter), path);
        assertTrue(output.startsWith("exit 0\n"), output);
        assertTrue(
            Files.readString(registryArguments(directory.resolve(starter)))
                .startsWith("--refresh-with " + tools.resolve("pnpm") + " --lockfile "),
            output
        );
    }

    @SneakyThrows
    private static void stopsWithoutTheToolchain(String starter, Path directory) {
        Path empty = Files.createDirectories(directory.resolve(starter).resolve("empty"));
        String output = refresh(starter, directory.resolve(starter), empty.toString());
        assertTrue(output.startsWith("exit 1\n"), output);
        assertTrue(output.contains("no pnpm is on the path; build through sh .airness/toolchain.sh run mvn"), output);
        assertFalse(Files.exists(registryArguments(directory.resolve(starter))), output);
    }

    @SneakyThrows
    private static List<String> starters() {
        try (Stream<Path> directories = Files.list(SelfModules.repository().resolve("airness-starters"))) {
            List<String> starters = directories.filter(starter -> Files.isRegularFile(starter.resolve(POM)))
                .map(starter -> starter.getFileName().toString())
                .sorted()
                .toList();
            assertFalse(starters.isEmpty(), "a check that ran no starter proves nothing about the starters");
            return starters;
        }
    }

    private static Path registryArguments(Path directory) {
        return directory.resolve("project").resolve(".airness").resolve(REGISTRY_ARGUMENTS);
    }

    /**
     * Runs the refresh a starter declares on the given path, and answers its exit status followed by its output.
     */
    @SneakyThrows
    private static String refresh(String starter, Path directory, String path) {
        Path repository = directory.resolve("repository");
        Path project = directory.resolve("project");
        Files.createDirectories(project.resolve(".airness"));
        Files.writeString(
            project.resolve(".airness/npm-registry.py"),
            "import pathlib, sys\n"
                + "pathlib.Path(sys.argv[0]).with_name('" + REGISTRY_ARGUMENTS + "')"
                + ".write_text(' '.join(sys.argv[1:]))\n"
        );
        Map<String, String> properties = Map.of(
            "${settings.localRepository}", repository.toString(),
            "${project.basedir}", project.toString(),
            "${project.parent.version}", "1.0.0"
        );
        List<String> command = Stream.concat(
            Stream.of("/bin/sh"),
            arguments(starter).stream().map(argument -> filled(argument, properties))
        ).toList();
        ProcessBuilder builder = new ProcessBuilder(command).directory(project.toFile()).redirectErrorStream(true);
        builder.environment().put("PATH", path);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return "exit " + process.waitFor() + "\n" + output;
    }

    @SneakyThrows
    private static List<String> arguments(String starter) {
        Path pom = SelfModules.repository().resolve("airness-starters").resolve(starter).resolve(POM);
        NodeList executions = Xml.parse(Files.readString(pom)).getElementsByTagName("execution");
        Element refresh = IntStream.range(0, executions.getLength())
            .mapToObj(index -> (Element) executions.item(index))
            .filter(execution -> "harness-lock-refresh".equals(Xml.idTextOrEmpty(execution)))
            .findFirst()
            .orElseThrow(() -> new AssertionError(pom + " binds no harness-lock-refresh"));
        return Xml.firstChild(refresh, "configuration")
            .flatMap(configuration -> Xml.firstChild(configuration, "arguments"))
            .map(arguments -> Xml.children(arguments, "argument").stream().map(Element::getTextContent).toList())
            .orElseThrow(() -> new AssertionError(pom + " gives harness-lock-refresh no arguments"));
    }

    private static String filled(String argument, Map<String, String> properties) {
        String filled = argument;
        for (Map.Entry<String, String> property : properties.entrySet()) {
            filled = filled.replace(property.getKey(), property.getValue());
        }
        return filled;
    }

    @SneakyThrows
    private static void executable(Path file) {
        Files.createDirectories(file.getParent());
        Files.writeString(file, "#!/bin/sh\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
}

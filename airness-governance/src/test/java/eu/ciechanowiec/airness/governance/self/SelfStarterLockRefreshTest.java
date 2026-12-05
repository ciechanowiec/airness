package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.ArchiveFixture;
import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The lock refresh each starter binds at validate installs the pinned pnpm first when it is missing.
 *
 * <p>node-install puts the pinned pnpm in place only at initialize, after the refresh, so the first build after an
 * upgrade that raises the pin found no pnpm to refresh the stale lock with. This runs the refresh a starter declares,
 * with its properties filled in, against a stand-in Maven and a stand-in registry helper that record their arguments.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class SelfStarterLockRefreshTest {

    private static final String POM = "pom.xml.fixture";

    private static final String PNPM_VERSION = "9.9.9";

    private static final String HARNESS_VERSION = "1.0.0";

    private static final int FAILED_INSTALL = 3;

    private static final String MAVEN_ARGUMENTS = "maven.args";

    private static final String REGISTRY_ARGUMENTS = "registry.args";

    @Test
    void installsTheMissingPinnedPnpmBeforeTheRefresh(@TempDir Path directory) {
        assertAll(starters().stream().map(starter -> () -> installsBeforeRefreshing(starter, directory)));
    }

    @Test
    void refreshesWithAnInstalledPinnedPnpmWithoutInstallingIt(@TempDir Path directory) {
        assertAll(starters().stream().map(starter -> () -> refreshesWithoutInstalling(starter, directory)));
    }

    @Test
    void stopsBeforeTheRefreshWhenTheInstallFails(@TempDir Path directory) {
        assertAll(starters().stream().map(starter -> () -> stopsAfterAFailedInstall(starter, directory)));
    }

    @SneakyThrows
    private static void installsBeforeRefreshing(String starter, Path directory) {
        Path repository = directory.resolve(starter).resolve("repository");
        String output = refresh(starter, directory.resolve(starter), 0, false);
        assertEquals(
            List.of(
                "--batch-mode --no-transfer-progress -Dmaven.repo.local=" + repository
                    + " eu.ciechanowiec:airness-maven-plugin:" + HARNESS_VERSION + ":node-install"
            ),
            Files.readAllLines(mavenArguments(directory.resolve(starter))), output
        );
        assertTrue(
            Files.readString(registryArguments(directory.resolve(starter)))
                .startsWith("--refresh-with " + pnpm(repository) + " --lockfile "),
            output
        );
    }

    private static void refreshesWithoutInstalling(String starter, Path directory) {
        String output = refresh(starter, directory.resolve(starter), 0, true);
        assertFalse(Files.exists(mavenArguments(directory.resolve(starter))), output);
        assertTrue(Files.exists(registryArguments(directory.resolve(starter))), output);
    }

    private static void stopsAfterAFailedInstall(String starter, Path directory) {
        String output = refresh(starter, directory.resolve(starter), FAILED_INSTALL, false);
        assertTrue(output.startsWith("exit " + FAILED_INSTALL + "\n"), output);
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

    private static Path mavenArguments(Path directory) {
        return directory.resolve("maven").resolve(MAVEN_ARGUMENTS);
    }

    private static Path registryArguments(Path directory) {
        return directory.resolve("project").resolve(".airness").resolve(REGISTRY_ARGUMENTS);
    }

    /**
     * Runs the refresh a starter declares, and answers its exit status followed by its output.
     */
    @SneakyThrows
    private static String refresh(String starter, Path directory, int installExit, boolean installed) {
        Path repository = directory.resolve("repository");
        Path project = directory.resolve("project");
        Files.createDirectories(project.resolve(".airness"));
        Path pluginDirectory = Files.createDirectories(
            repository.resolve("eu/ciechanowiec/airness-maven-plugin").resolve(HARNESS_VERSION)
        );
        Files.move(
            new ArchiveFixture(directory).jar(
                Map.of("eu/ciechanowiec/airness/node/toolchain.properties", "pnpm.version=" + PNPM_VERSION + "\n")
            ),
            pluginDirectory.resolve("airness-maven-plugin-" + HARNESS_VERSION + ".jar")
        );
        Path pnpm = pnpm(repository);
        if (installed) {
            executable(pnpm, "#!/bin/sh\n");
        }
        Files.writeString(
            project.resolve(".airness/npm-registry.py"),
            "import pathlib, sys\n"
                + "pathlib.Path(sys.argv[0]).with_name('" + REGISTRY_ARGUMENTS + "')"
                + ".write_text(' '.join(sys.argv[1:]))\n"
        );
        String install = installExit == 0
            ? "mkdir -p '" + pnpm.getParent() + "' && printf '#!/bin/sh\\n' > '" + pnpm + "'"
                + " && chmod +x '" + pnpm + "'\n"
            : "";
        Path maven = directory.resolve("maven");
        executable(
            maven.resolve("bin/mvn"),
            "#!/bin/sh\nprintf '%s\\n' \"$*\" > '" + maven.resolve(MAVEN_ARGUMENTS) + "'\n" + install
                + "exit " + installExit + "\n"
        );
        Map<String, String> properties = Map.of(
            "${settings.localRepository}", repository.toString(),
            "${project.basedir}", project.toString(),
            "${project.parent.version}", HARNESS_VERSION,
            "${maven.home}", maven.toString()
        );
        List<String> command = Stream.concat(
            Stream.of("sh"),
            arguments(starter).stream().map(argument -> filled(argument, properties))
        ).toList();
        Process process = new ProcessBuilder(command).directory(project.toFile()).redirectErrorStream(true).start();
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

    /**
     * The pnpm the refresh names, at the path node-install gives it on this machine.
     */
    private static Path pnpm(Path repository) {
        String system = System.getProperty("os.name").startsWith("Mac") ? "darwin" : "linux";
        String architecture = List.of("aarch64", "arm64").contains(System.getProperty("os.arch")) ? "arm64" : "x64";
        return repository.resolve(".airness/toolchain")
            .resolve("pnpm-%s-%s-%s".formatted(PNPM_VERSION, system, architecture))
            .resolve("pnpm");
    }

    @SneakyThrows
    private static void executable(Path file, String content) {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
}

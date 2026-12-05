package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

/**
 * A format run leaves pnpm-lock.yaml to the next ordinary build.
 *
 * <p>The lock refresh a starter binds at validate rewrites the tracked lock whenever the installed SNAPSHOT harness
 * package differs from the integrity the lock records, as it does each time a harness is installed from another
 * tree under the same version, and then stops the build. A format run that did so rewrote a tracked file it was
 * never asked to touch. The Java parent therefore hands every exec execution a switch the format profile alone turns
 * on, and the managed registry helper, given it, names a stale lock and refreshes nothing.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class SelfFormatLockRefreshTest {

    private static final String SKIP = "airness.lock.refresh.skip";

    private static final String VARIABLE = "AIRNESS_LOCK_REFRESH_SKIP";

    private static final String HELPER
        = "airness-assets/src/main/resources/airness/project-files/node/.airness/npm-registry.py.asset";

    private static final String REFRESHED = "pnpm.args";

    private static final String SUCCESS = "exit 0\n";

    @Test
    void turnsTheSwitchOnUnderTheFormatProfileAlone() {
        Element parent = javaParent();
        Optional<String> ordinary = Xml.firstChild(parent, "properties")
            .flatMap(properties -> Xml.text(properties, SKIP));
        Optional<String> formatting = formatProfile(parent).flatMap(properties -> Xml.text(properties, SKIP));
        Optional<String> handed = managedExec(parent)
            .flatMap(plugin -> Xml.firstChild(plugin, "configuration"))
            .flatMap(configuration -> Xml.firstChild(configuration, "environmentVariables"))
            .flatMap(variables -> Xml.text(variables, VARIABLE));
        assertAll(
            () -> assertEquals(Optional.of("false"), ordinary, "an ordinary build refreshes the lock"),
            () -> assertEquals(Optional.of("true"), formatting, "a format run leaves the lock alone"),
            () -> assertEquals(Optional.of("${" + SKIP + "}"), handed, "every exec execution is handed the switch")
        );
    }

    @Test
    void leavesAStaleLockAloneWhileFormatting(@TempDir Path directory) {
        String output = refresh(directory, "true");
        assertAll(
            () -> assertTrue(output.startsWith(SUCCESS), output),
            () -> assertTrue(output.contains("This run only formats, so it leaves the lock as it is."), output),
            () -> assertFalse(Files.exists(directory.resolve(REFRESHED)), "the refresh ran pnpm: " + output),
            () -> assertFalse(Files.exists(directory.resolve("pnpm-lock.yaml")), output)
        );
    }

    @Test
    void refreshesAStaleLockOutsideFormatting(@TempDir Path directory) {
        String output = refresh(directory, "false");
        assertAll(
            () -> assertFalse(output.startsWith(SUCCESS), output),
            () -> assertTrue(Files.exists(directory.resolve(REFRESHED)), "the refresh did not run pnpm: " + output)
        );
    }

    @SneakyThrows
    private static Element javaParent() {
        Path pom = SelfModules.repository().resolve("airness-parent-java/pom.xml");
        return Xml.parse(Files.readString(pom)).getDocumentElement();
    }

    private static Optional<Element> formatProfile(Element project) {
        return Xml.firstChild(project, "profiles").stream()
            .flatMap(profiles -> Xml.children(profiles, "profile").stream())
            .filter(profile -> "format".equals(Xml.idTextOrEmpty(profile)))
            .findFirst()
            .flatMap(profile -> Xml.firstChild(profile, "properties"));
    }

    private static Optional<Element> managedExec(Element project) {
        return Xml.firstChild(project, "build")
            .flatMap(build -> Xml.firstChild(build, "pluginManagement"))
            .flatMap(management -> Xml.firstChild(management, "plugins"))
            .stream()
            .flatMap(plugins -> Xml.children(plugins, "plugin").stream())
            .filter(plugin -> Xml.text(plugin, "artifactId").filter("exec-maven-plugin"::equals).isPresent())
            .findFirst();
    }

    /**
     * Runs the managed registry helper's refresh on a project whose lock does not exist yet, which it treats as a
     * stale lock, with a stand-in pnpm that records its arguments, and answers its exit status and output.
     */
    @SneakyThrows
    private static String refresh(Path directory, String switchValue) {
        Path pnpm = directory.resolve("bin/pnpm");
        Files.createDirectories(pnpm.getParent());
        Files.writeString(pnpm, "#!/bin/sh\nprintf '%s\\n' \"$*\" > '" + directory.resolve(REFRESHED) + "'\n");
        Files.setPosixFilePermissions(pnpm, PosixFilePermissions.fromString("rwxr-xr-x"));
        Files.writeString(directory.resolve("package.json"), "{\"name\": \"fixture\"}\n");
        ProcessBuilder builder = new ProcessBuilder(
            List.of(
                "python3", SelfModules.repository().resolve(HELPER).toString(), "--refresh-with", pnpm.toString(),
                "--lockfile", directory.resolve("pnpm-lock.yaml").toString(), "--fresh",
                directory.resolve("absent.tgz").toString()
            )
        ).directory(directory.toFile()).redirectErrorStream(true);
        Map<String, String> environment = builder.environment();
        environment.remove("CI");
        environment.put(VARIABLE, switchValue);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return "exit " + process.waitFor() + "\n" + output;
    }
}

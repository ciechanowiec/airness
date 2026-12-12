package eu.ciechanowiec.airness.maven.asset;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The toolchain manifest pins, for every platform the toolchain supports, an archive of each tool that the
 * installer can fetch and check, and agrees with the Java version file the harness also manages.
 */
class ToolchainManifestTest {

    private static final String SHIPPED = "/airness/files/generic/";
    private static final List<String> PLATFORMS = List.of("linux-x64", "linux-arm64", "macos-arm64");
    // A tool scoped to the dev container runs only inside it, and the image the dev container starts from is
    // fetched for the Linux it builds, both of which are Linux whatever the host is.
    private static final List<String> LINUX_PLATFORMS = List.of("linux-x64", "linux-arm64");
    private static final List<String> LINUX_SCOPES = List.of("devcontainer", "image");
    private static final List<String> TOOLS = List.of("buildx", "compose", "docker", "jdk", "maven", "ubuntu");

    @Test
    void pinsAFetchableArchiveOfEachToolForEveryPlatform() {
        Properties manifest = manifest();
        List<List<String>> pairs = TOOLS.stream()
            .flatMap(tool -> platforms(manifest, tool).stream().map(platform -> List.of(tool, platform)))
            .toList();
        for (List<String> pair : pairs) {
            String tool = pair.getFirst();
            String platform = pair.getLast();
            String base = pin(manifest, tool, "base", platform);
            assertAll(
                () -> assertTrue(manifest.getProperty(tool + ".version", "").matches("\\d+(\\.\\d+)+(\\+\\d+)?")),
                () -> assertFalse(manifest.getProperty(tool + ".license", "").isBlank(), tool),
                () -> assertTrue(base.startsWith("https://") && base.endsWith("/"), base),
                () -> assertTrue(addressed(pin(manifest, tool, "fallback", platform)), tool + " fallback"),
                () -> assertTrue(fetchable(manifest, tool, platform), tool + " on " + platform),
                () -> assertTrue(pin(manifest, tool, "sha256", platform).matches("[0-9a-f]{64}"), tool)
            );
        }
    }

    @Test
    void pinsNoToolTheInstallerIsNotKnownToInstall() {
        List<String> pinned = manifest().stringPropertyNames().stream()
            .filter(key -> key.endsWith(".version"))
            .map(key -> key.substring(0, key.indexOf('.')))
            .sorted()
            .toList();
        assertEquals(TOOLS, pinned);
    }

    @Test
    @SneakyThrows
    void pinsTheJdkOfTheJavaVersionTheHarnessManages() {
        String major = javaVersion().strip();
        String version = manifest().getProperty("jdk.version", "");
        assertTrue(version.startsWith(major + "."), version);
    }

    private static List<String> platforms(Properties manifest, String tool) {
        return LINUX_SCOPES.contains(manifest.getProperty(tool + ".scope", "")) ? LINUX_PLATFORMS : PLATFORMS;
    }

    // A fallback is optional, and one that is pinned is an address of the same form as a base.
    private static boolean addressed(String fallback) {
        boolean secure = fallback.startsWith("https://");
        boolean directory = fallback.endsWith("/");
        boolean pinned = secure && directory;
        return fallback.isEmpty() || pinned;
    }

    // An archive is a gzipped tar, and a download installed under an executable name is the executable itself.
    private static boolean fetchable(Properties manifest, String tool, String platform) {
        String archive = pin(manifest, tool, "archive", platform);
        boolean executable = manifest.containsKey(tool + ".executable");
        return executable ? !archive.isBlank() : archive.endsWith(".tar.gz") || archive.endsWith(".tgz");
    }

    private static String pin(Properties manifest, String tool, String key, String platform) {
        return Optional.ofNullable(manifest.getProperty(tool + '.' + key + '.' + platform))
            .or(() -> Optional.ofNullable(manifest.getProperty(tool + '.' + key)))
            .orElse("");
    }

    @SneakyThrows
    private static Properties manifest() {
        Properties manifest = new Properties();
        try (Reader reader = new InputStreamReader(shipped(".airness/toolchain.properties.asset"), UTF_8)) {
            manifest.load(reader);
        }
        return manifest;
    }

    @SneakyThrows
    private static String javaVersion() {
        try (InputStream file = shipped(".java-version.asset")) {
            return new String(file.readAllBytes(), UTF_8);
        }
    }

    private static InputStream shipped(String path) {
        return Optional.ofNullable(ToolchainManifestTest.class.getResourceAsStream(SHIPPED + path)).orElseThrow();
    }
}

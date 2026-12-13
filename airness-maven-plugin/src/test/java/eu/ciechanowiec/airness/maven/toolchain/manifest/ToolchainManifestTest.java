package eu.ciechanowiec.airness.maven.toolchain.manifest;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The manifest names its tools by their version keys, and each tool's release, scope and minimum.
 */
class ToolchainManifestTest {

    private static final String KIT = "kit";

    private static final String TEXT = """
        # A comment
        kit.version=1.2.3
        kit.scope=devcontainer
        kit.minimum=1.0.0
        kit.base.linux-x64=https://example.org/
        app.version=4.5.6
        """;

    @Test
    @SneakyThrows
    void readsEachToolsReleaseScopeAndMinimum() {
        ToolchainManifest manifest = ToolchainManifest.read(new ByteArrayInputStream(TEXT.getBytes(UTF_8)));
        assertAll(
            () -> assertEquals(List.of("app", KIT), manifest.tools()),
            () -> assertEquals("1.2.3", manifest.version(KIT)),
            () -> assertEquals(ToolScope.DEVCONTAINER, manifest.scope(KIT)),
            () -> assertEquals(ToolScope.EVERYWHERE, manifest.scope("app")),
            () -> assertEquals(Optional.of("1.0.0"), manifest.minimum(KIT)),
            () -> assertEquals(Optional.empty(), manifest.minimum("app")),
            () -> assertThrows(IllegalArgumentException.class, () -> manifest.version("other"))
        );
    }

    @Test
    void readsTheManifestThePluginShips() {
        ToolchainManifest manifest = ToolchainManifest.shipped();
        assertAll(
            () -> assertEquals(ToolScope.EVERYWHERE, manifest.scope("jdk")),
            () -> assertEquals(ToolScope.IMAGE, manifest.scope("ubuntu")),
            () -> assertEquals(Optional.of("29.0.0"), manifest.minimum("docker"))
        );
    }

    @Test
    @SneakyThrows
    void readsAKeyForOnePlatformBeforeTheKeyForEveryPlatform() {
        ToolchainManifest manifest = ToolchainManifest.read(
            new ByteArrayInputStream(
                "kit.version=1.0.0\nkit.base=https://all/\nkit.base.linux-x64=https://one/\n".getBytes(UTF_8)
            )
        );
        assertAll(
            () -> assertEquals(Optional.of("https://one/"), manifest.value(KIT, "base", "linux-x64")),
            () -> assertEquals(Optional.of("https://all/"), manifest.value(KIT, "base", "macos-arm64")),
            () -> assertEquals(Optional.empty(), manifest.value(KIT, "sha256", "linux-x64"))
        );
    }

    @Test
    void namesTheSupportedPlatformsAsTheInstallerDoesAndRefusesAnyOther() {
        assertAll(
            () -> assertEquals("macos-arm64", ToolchainManifest.platform("Mac OS X", "aarch64")),
            () -> assertEquals("linux-x64", ToolchainManifest.platform("Linux", "amd64")),
            () -> assertEquals("linux-x64", ToolchainManifest.platform("Linux", "x86_64")),
            () -> assertEquals("linux-arm64", ToolchainManifest.platform("Linux", "aarch64")),
            () -> assertThrows(IllegalStateException.class, () -> ToolchainManifest.platform("Mac OS X", "x86_64")),
            () -> assertThrows(IllegalStateException.class, () -> ToolchainManifest.platform("Linux", "s390x")),
            () -> assertTrue(
                String.valueOf(
                    assertThrows(
                        IllegalStateException.class, () -> ToolchainManifest.platform("Windows 11", "amd64")
                    ).getMessage()
                ).endsWith("not Windows 11 amd64")
            )
        );
    }

    @Test
    void refusesAScopeItDoesNotKnow() {
        assertThrows(IllegalArgumentException.class, () -> ToolScope.named("everywhere-else"));
    }
}

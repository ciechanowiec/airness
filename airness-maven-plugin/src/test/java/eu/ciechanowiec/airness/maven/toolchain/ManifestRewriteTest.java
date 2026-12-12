package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import org.junit.jupiter.api.Test;

/**
 * A move writes the release in every spelling its addresses use, replaces the checksum of every archive the tool
 * now names, and leaves every other line, including another tool's, as it was.
 */
class ManifestRewriteTest {

    @Test
    void movesTemurinInEverySpellingAndReplacesEachPlatformsChecksum() {
        String manifest = """
            # Temurin 25.0.5.1+2 stays in this comment
            jdk.version=25.0.5.1+2
            jdk.license=GPL-2.0-only WITH Classpath-exception-2.0
            jdk.base=https://example.org/jdk-25.0.5.1%2B2/
            jdk.archive.linux-x64=OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz
            jdk.sha256.linux-x64=old
            jdk.home.macos-arm64=Contents/Home
            maven.version=3.10.2
            """;
        assertEquals(
            """
                # Temurin 25.0.5.1+2 stays in this comment
                jdk.version=25.0.6+7
                jdk.license=GPL-2.0-only WITH Classpath-exception-2.0
                jdk.base=https://example.org/jdk-25.0.6%2B7/
                jdk.archive.linux-x64=OpenJDK25U-jdk_x64_linux_hotspot_25.0.6_7.tar.gz
                jdk.sha256.linux-x64=sum-of-/jdk-25.0.6+7/OpenJDK25U-jdk_x64_linux_hotspot_25.0.6_7.tar.gz
                jdk.home.macos-arm64=Contents/Home
                maven.version=3.10.2
                """,
            new ManifestRewrite(manifest).moved("jdk", "25.0.5.1+2", "25.0.6+7", ManifestRewriteTest::digest).text()
        );
    }

    @Test
    void movesAReleaseThatContainsTheOldOneOnceAndChecksAPlatformIndependentArchive() {
        String manifest = """
            maven.version=3.10.2
            maven.base=https://example.org/apache-maven/3.10.2/
            maven.archive=apache-maven-3.10.2-bin.tar.gz
            maven.sha256=old
            """;
        assertEquals(
            """
                maven.version=3.10.20
                maven.base=https://example.org/apache-maven/3.10.20/
                maven.archive=apache-maven-3.10.20-bin.tar.gz
                maven.sha256=sum-of-/apache-maven/3.10.20/apache-maven-3.10.20-bin.tar.gz
                """,
            new ManifestRewrite(manifest).moved("maven", "3.10.2", "3.10.20", ManifestRewriteTest::digest).text()
        );
    }

    private static String digest(URI address) {
        return "sum-of-" + address.getPath();
    }
}

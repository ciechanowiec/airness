package eu.ciechanowiec.airness.maven.report.evidence;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Each runtime is asked about under the name an OSV ecosystem files its advisories by, and its findings name the
 * runtime's own package URL.
 */
class RuntimeQueriesTest {

    @Test
    void asksAboutEachRuntimeUnderTheNameItsAdvisoriesAreFiledBy() {
        assertAll(
            () -> assertEquals(
                Optional.of(new OsvQuery("pkg:generic/node@26.15.1", "Bitnami", "node", "26.15.1")),
                RuntimeQueries.of("pkg:generic/node@26.15.1?checksum=sha256:abc")
            ),
            () -> assertEquals(
                Optional.of(new OsvQuery("pkg:npm/%40pnpm/exe.linux-x64@12.31.0", "npm", "pnpm", "12.31.0")),
                RuntimeQueries.of("pkg:npm/%40pnpm/exe.linux-x64@12.31.0")
            )
        );
    }

    @Test
    void asksAboutJavaByItsMajorVersionAboveAnyRevisionOfUbuntu() {
        assertAll(
            () -> assertEquals(
                Optional.of(
                    new OsvQuery("pkg:generic/openjdk@25.0.5.1%2B2", "Ubuntu:26.04:LTS", "openjdk-25", "25.0.5.1+2-99")
                ), RuntimeQueries.of("pkg:generic/openjdk@25.0.5.1%2B2")
            ),
            () -> assertEquals(
                Optional.of(new OsvQuery("pkg:generic/openjdk@25%2B36", "Ubuntu:26.04:LTS", "openjdk-25", "25+36-99")),
                RuntimeQueries.of("pkg:generic/openjdk@25%2B36"), "a first release has no further numbers"
            ),
            () -> assertEquals(
                Optional.of(new OsvQuery("pkg:generic/openjdk@25", "Ubuntu:26.04:LTS", "openjdk-25", "25-99")),
                RuntimeQueries.of("pkg:generic/openjdk@25")
            ),
            () -> assertEquals(
                "openjdk-lts", RuntimeQueries.of("pkg:generic/openjdk@11.0.33%2B9").orElseThrow().name(),
                "Ubuntu packages Java 11 without its version"
            )
        );
    }

    @Test
    void asksAboutJavaInTheUbuntuReleaseTheToolchainPins() {
        String release = ToolchainManifest.shipped().version("ubuntu").replaceFirst("^(\\d+\\.\\d+).*", "$1");
        assertEquals(
            "Ubuntu:" + release + ":LTS", RuntimeQueries.of("pkg:generic/openjdk@25").orElseThrow().ecosystem(),
            "check that the new release of Ubuntu packages the pinned Java, then name it in RuntimeQueries"
        );
    }

    @Test
    void asksAboutARuntimeOfTheToolchainAlikeAndReportsItUnderItsOwnName() {
        assertAll(
            () -> assertEquals(
                Optional.of(new OsvQuery("pkg:generic/toolchain/node@26.15.1", "Bitnami", "node", "26.15.1")),
                RuntimeQueries.of("pkg:generic/toolchain/node@26.15.1?checksum=sha256:abc")
            ),
            () -> assertEquals(
                "openjdk-25", RuntimeQueries.of("pkg:generic/toolchain/openjdk@25.0.5.1%2B2").orElseThrow().name()
            ),
            () -> assertTrue(RuntimeQueries.runtime("pkg:generic/toolchain/openjdk@25.0.5.1%2B2"))
        );
    }

    @Test
    void asksAboutTheMavenOfTheToolchainAsItsCoreLibrary() {
        String maven = "pkg:generic/toolchain/maven@3.10.3";
        assertAll(
            () -> assertEquals(
                Optional.of(new OsvQuery(maven, "Maven", "org.apache.maven:maven-core", "3.10.3")),
                RuntimeQueries.of(maven + "?checksum=sha256:abc")
            ),
            () -> assertTrue(RuntimeQueries.runtime(maven)),
            () -> assertFalse(RuntimeQueries.runtime("pkg:maven/org.apache.maven/maven-core@3.10.3")),
            () -> assertEquals(Optional.empty(), RuntimeQueries.of("pkg:maven/org.apache.maven/maven-core@3.10.3"))
        );
    }

    @Test
    void asksAboutTheJqOfTheToolchainAsItsRepository() {
        String jq = "pkg:generic/toolchain/jq@1.8.2";
        assertAll(
            () -> assertEquals(
                Optional.of(new OsvQuery(jq, "GIT", "https://github.com/jqlang/jq", "jq-1.8.2")), RuntimeQueries.of(jq)
            ),
            () -> assertTrue(RuntimeQueries.runtime(jq))
        );
    }

    @Test
    void leavesEveryOtherPackageToItsOwnQuery() {
        assertAll(
            () -> assertEquals(Optional.empty(), RuntimeQueries.of("pkg:npm/pnpm@12.31.0")),
            () -> assertEquals(Optional.empty(), RuntimeQueries.of("pkg:generic/node-exporter@1.9.1")),
            () -> assertEquals(1, RuntimeQueries.all(List.of("pkg:npm/a@1.0.0", "pkg:generic/node@26.15.1")).size()),
            () -> assertTrue(RuntimeQueries.runtime("pkg:generic/openjdk@25.0.5.1%2B2")),
            () -> assertFalse(
                RuntimeQueries.runtime("pkg:npm/%40pnpm/exe.linux-x64@12.31.0"), "an image lists pnpm as an npm package"
            ),
            () -> assertFalse(RuntimeQueries.runtime("pkg:maven/org.openjdk/jol@0.17"))
        );
    }
}

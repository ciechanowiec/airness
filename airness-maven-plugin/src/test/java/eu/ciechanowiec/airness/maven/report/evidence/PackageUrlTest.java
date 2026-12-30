package eu.ciechanowiec.airness.maven.report.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A report package outside Maven is named by its package URL, which becomes its SBOM component.
 */
class PackageUrlTest {

    private static final int SHA256_LENGTH = 64;

    @Test
    void readsAScopedNpmPackage() {
        PackageUrl url = PackageUrl.parse("pkg:npm/%40scope/kit@2.0.0");
        assertEquals("@scope", url.namespace());
        assertEquals("kit", url.name());
        assertEquals("2.0.0", url.version());
        Map<String, Object> component = url.component(List.of(), List.of());
        assertEquals("@scope", component.get("group"));
        assertEquals("pkg:npm/%40scope/kit@2.0.0", component.get("bom-ref"));
        assertFalse(component.containsKey("hashes"));
    }

    @Test
    void carriesTheChecksumOfAPinnedToolAsItsHash() {
        String hash = "a".repeat(SHA256_LENGTH);
        PackageUrl url = PackageUrl.parse("pkg:generic/node@26.11.1?checksum=sha256:" + hash);
        assertEquals("", url.namespace());
        assertEquals(hash, url.sha256());
        assertEquals(
            List.of(Map.of("alg", "SHA-256", "content", hash)), url.component(List.of(), List.of()).get("hashes")
        );
    }

    @Test
    void namesAContainerImageAsAContainerWithItsDigestAsItsHash() {
        String hash = "b".repeat(SHA256_LENGTH);
        Map<String, Object> component = PackageUrl.parse(
            "pkg:docker/opentofu/opentofu@1.13.14?checksum=sha256:" + hash + "&repository_url=ghcr.io"
        ).component(List.of(), List.of());
        assertEquals("container", component.get("type"));
        assertEquals("opentofu", component.get("group"));
        assertEquals("1.13.14", component.get("version"));
        assertEquals(List.of(Map.of("alg", "SHA-256", "content", hash)), component.get("hashes"));
    }

    @Test
    void decodesAVersionWhicheverWayItsPlusIsWritten() {
        assertEquals("25.0.5.1+2", PackageUrl.parse("pkg:generic/openjdk@25.0.5.1%2B2").version());
        assertEquals("25.0.5.1+2", PackageUrl.parse("pkg:generic/openjdk@25.0.5.1+2").version());
    }

    @Test
    void readsACarriedPackageWithoutAVersionAndAPartOfAPackage() {
        PackageUrl carried = PackageUrl.parse(
            "pkg:npm/%40hapi/accept?carried_by=next%4016.5.3&path=dist/compiled/%40hapi/accept"
        );
        assertEquals("@hapi", carried.namespace());
        assertEquals("accept", carried.name());
        assertEquals("", carried.version());
        PackageUrl part = PackageUrl.parse("pkg:npm/next@16.5.3#dist/compiled/%40vercel/og/satori");
        assertEquals("next/dist/compiled/@vercel/og/satori", part.name());
        assertEquals("16.5.3", part.version());
        PackageUrl entry = PackageUrl.parse("pkg:npm/%40apollo/client/core@1.0.0");
        assertEquals("@apollo/client/core", entry.qualified(), "a manifest can name an entry of a scoped package");
        assertEquals("1.0.0", entry.version());
    }

    @Test
    void readsAPackageWithoutAVersionAndRefusesWhatIsNoPackageUrl() {
        assertEquals("", PackageUrl.parse("pkg:npm/private-app").version());
        assertFalse(PackageUrl.parse("pkg:npm/private-app").component(List.of(), List.of()).containsKey("version"));
        assertThrows(IllegalArgumentException.class, () -> PackageUrl.parse("com.example:library:1.0"));
    }
}

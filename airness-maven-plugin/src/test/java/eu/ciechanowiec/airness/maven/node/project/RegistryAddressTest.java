package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.http.HttpClient;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A registry address that is no URL is refused with the address named and its credential left out.
 */
class RegistryAddressTest {

    private static final String CREDENTIAL = String.join(":", "reader", "secret");

    @Test
    void namesARegistryAddressThatIsNoUrlWithoutItsCredential() {
        IllegalStateException refused = assertThrows(
            IllegalStateException.class, () -> RegistryAddress.parse("https://user:" + CREDENTIAL + "@npm corp/?a=1")
        );
        assertEquals(
            "The npm configuration names https://npm corp/ as a registry, which is no URL; correct the address in"
                + " .npmrc or the npm_config_registry variable",
            refused.getMessage()
        );
        assertEquals(Optional.empty(), Optional.ofNullable(refused.getCause()), "the parser's message quotes it whole");
        assertEquals("https://npm corp/", RegistryAddress.withoutCredentials("https://u:p/a@ss@npm corp/#t=1"));
        assertEquals("npm corp/\"", RegistryAddress.withoutCredentials("\"u:p/a@npm corp/\""), "no scheme, quoted");
        assertEquals("https://npm corp/", RegistryAddress.withoutCredentials("https://npm corp/"));
        assertEquals("y", RegistryAddress.withoutCredentials("u:p@h://x@y"), "no user information passes for a scheme");
        assertEquals("https://npm corp/", RegistryAddress.withoutCredentials("https://u:p?a#ss@npm corp/?t=1"));
        NpmRegistries malformed = new NpmRegistries(
            Map.of("registry", "https://npm corp/"), HttpClient.newHttpClient()
        );
        assertThrows(IllegalStateException.class, () -> malformed.versions("vitest"), "a finding rather than a crash");
    }
}

package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Versions are ordered as dpkg orders them: the epoch first, a tilde before everything, letters before other
 * characters, and runs of digits as numbers.
 */
class DebianVersionTest {

    @Test
    void ordersVersionsAsDpkgDoes() {
        assertAll(
            () -> assertTrue(below("8.18.0-1ubuntu2.8", "8.18.0-1ubuntu2.10")),
            () -> assertTrue(below("1.0~rc1", "1.0")),
            () -> assertTrue(below("26.2.4-1ubuntu1~26.04.1", "26.2.4-1ubuntu1")),
            () -> assertTrue(below("2.0", "1:0.9")),
            () -> assertTrue(below("1.18.4-3", "1.18.4-3ubuntu1")),
            () -> assertTrue(below("1.0", "1.0a")),
            () -> assertTrue(below("1.0a", "1.0+")),
            () -> assertTrue(below("16-20260322-1ubuntu1", "16-20260322-1ubuntu1.1")),
            () -> assertTrue(below("2:1.8.13-1", "2:1.8.13-1ubuntu0.1"))
        );
    }

    @Test
    void holdsEqualVersionsEqual() {
        assertAll(
            () -> assertEquals(0, DebianVersion.ORDER.compare("1:2.53.0-1ubuntu1.2", "01:2.53.0-1ubuntu1.2")),
            () -> assertEquals(0, DebianVersion.ORDER.compare("1.0", "0:1.0")),
            () -> assertEquals(0, DebianVersion.ORDER.compare("1.0", "1.00"))
        );
    }

    private static boolean below(String lower, String higher) {
        return DebianVersion.ORDER.compare(lower, higher) < 0 && DebianVersion.ORDER.compare(higher, lower) > 0;
    }
}

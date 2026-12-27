package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A module builds a JAR or no archive, since no check reads any other.
 */
class PackagingCheckTest {

    @Test
    void refusesAnArchiveNoCheckReads() {
        assertEquals(
            List.of("<packaging>war</packaging> builds an archive no check reads"),
            new PackagingCheck("war").findings().getFirst().offences()
        );
        assertEquals(List.of("war", "ear", "rar", "ejb"), refused("war", "ear", "rar", "ejb"));
    }

    @Test
    void acceptsAJarAndAModuleThatBuildsNone() {
        assertEquals(List.of(), refused("jar", "pom", "maven-plugin", "bundle"));
    }

    private static List<String> refused(String... packagings) {
        return Stream.of(packagings)
            .filter(packaging -> !new PackagingCheck(packaging).findings().getFirst().clean()).toList();
    }
}

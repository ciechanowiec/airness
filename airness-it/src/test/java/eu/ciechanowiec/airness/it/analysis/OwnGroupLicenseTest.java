package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.regex.Matcher;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A proprietary project's own artifacts carry its own license, which the dependency allowlist does not admit and has
// no business judging: a library its owner publishes under the same group passes the license check.
@Tag("analysis")
@ResourceLock("analysis")
class OwnGroupLicenseTest {

    private static final String LIBRARY_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>
            <groupId>org.sample</groupId>
            <artifactId>own-group-library</artifactId>
            <version>1.0.0</version>
            <packaging>pom</packaging>
            <licenses>
                <license>
                    <name>LicenseRef-Proprietary</name>
                </license>
            </licenses>
        </project>
        """;

    private static final String OWN_DEPENDENCY = """

            <dependencies>
                <dependency>
                    <groupId>org.sample</groupId>
                    <artifactId>own-group-library</artifactId>
                    <version>1.0.0</version>
                    <type>pom</type>
                    <scope>compile</scope>
                </dependency>
            </dependencies>
        """;

    @Test
    void theLibraryOfTheProjectOwnerInstalls() {
        assertEquals(0, Run.INSTALL.status(), Run.INSTALL::toString);
    }

    @Test
    void aProprietaryLibraryOfTheProjectOwnerPassesTheAllowlist() {
        assertEquals(0, Run.LICENSE.status(), Run.LICENSE::toString);
    }

    @Test
    void theLibraryOfTheProjectOwnerIsNotJudgedAsThirdParty() {
        assertFalse(Run.LICENSE.matches("LicenseRef-Proprietary"), Run.LICENSE::toString);
    }

    /**
     * The builds every test reads, the library's installation and then the consumer's license check, run once, when
     * the first test reaches them.
     */
    private static final class Run {

        private static final Consumer LIBRARY = Consumer.empty("own-group-library").write("pom.xml", LIBRARY_POM);
        private static final Execution INSTALL = LIBRARY.maven(
            "own_group_install",
            "install:install-file",
            "-Dfile=" + LIBRARY.directory().resolve("pom.xml"),
            "-DpomFile=" + LIBRARY.directory().resolve("pom.xml"),
            "-Dpackaging=pom"
        );
        private static final Consumer CONSUMER = Consumer.copy("own-group-license").edit(
            "pom.xml",
            pom -> pom.replaceFirst("(\n {4}</properties>\n)", "$1" + Matcher.quoteReplacement(OWN_DEPENDENCY))
        );
        private static final Execution LICENSE = CONSUMER.maven(
            "own_group_license", "license:add-third-party@airness-check-dependency-licenses"
        );
    }
}

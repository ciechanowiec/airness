package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Published POMs spell allowed licenses differently. JobRunr also offers a commercial alternative. The real goal must
 * recognize the open license without a consumer merge or an artifact exemption.
 */
@Tag("maven")
@ResourceLock("maven")
class LicenseAliasTest {

    private static final String DEPENDENCIES = """
          <dependencies>
            <dependency>
              <groupId>com.adobe.xmp</groupId>
              <artifactId>xmpcore</artifactId>
              <version>6.1.11</version>
              <scope>runtime</scope>
            </dependency>
            <dependency>
              <groupId>org.jobrunr</groupId>
              <artifactId>jobrunr</artifactId>
              <version>8.8.2</version>
              <scope>runtime</scope>
            </dependency>
          </dependencies>
        """;

    @Test
    void thePublishedAdobeBsd3AliasIsRecognized() {
        assertEquals(0, Run.ALIAS.status(), Run.ALIAS::toString);
    }

    @Test
    void theInstalledLicenseGoalActuallyRan() {
        assertTrue(Run.ALIAS.matches("license:[^:]+:add-third-party"), Run.ALIAS::toString);
    }

    @Test
    void jobrunrSelectsItsAllowedLgplAlternative() {
        assertTrue(
            Run.ALIAS.matches("Commercial License.*org.jobrunr:jobrunr.*also (it is )?licensed under 'LGPL-3[.]0'"),
            Run.ALIAS::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("xmp-license-consumer")
            .edit("pom.xml", pom -> pom.replace("</project>", "\n" + DEPENDENCIES + "</project>"));
        private static final Execution ALIAS = CONSUMER.maven("license_bsd3_alias", "license:add-third-party");
    }
}

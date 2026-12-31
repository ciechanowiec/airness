package eu.ciechanowiec.airness.maven.report.software;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.maven.SelfModules;
import org.junit.jupiter.api.Test;

class AdocentReleaseTest {

    @Test
    void checksTheReportWithTheReleaseThisRepositoryManages() {
        String root = Repository.read(SelfModules.repository().resolve("pom.xml"));
        String release = "<adocent-maven-plugin.version>" + AdocentGoals.shipped() + "</adocent-maven-plugin.version>";
        assertTrue(root.contains(release), "raise adocent.properties together with adocent-maven-plugin.version");
    }
}

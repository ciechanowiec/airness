package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.apache.maven.model.Model;
import org.apache.maven.model.Scm;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

/**
 * A copyleft component's notices name the source repository its supplier declares, and none when it declares none.
 */
class MavenLicenseMetadataScmTest {

    @Test
    void readsTheSourceRepositoryASupplierDeclares() {
        String address = "https://github.com/qos-ch/logback";
        assertEquals(Optional.of(address), MavenLicenseMetadata.scm(supplier(address)));
    }

    @Test
    void readsNoSourceRepositoryWhereTheSupplierNamesNoneOrABlankOne() {
        assertEquals(Optional.empty(), MavenLicenseMetadata.scm(new MavenProject(new Model())));
        assertEquals(Optional.empty(), MavenLicenseMetadata.scm(supplier(" ")));
    }

    private static MavenProject supplier(String url) {
        Model model = new Model();
        Scm scm = new Scm();
        scm.setUrl(url);
        model.setScm(scm);
        return new MavenProject(model);
    }
}

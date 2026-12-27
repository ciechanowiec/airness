package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.maven.NpmFixture;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A sibling is read from the build that holds it, known by its whole coordinate, and its npm inventory must be current.
 */
class SiblingModulesTest {

    @TempDir
    private Path directory;

    @Test
    void takesNoOtherModuleForASibling() {
        Artifact sibling = this.artifact();
        MavenProject held = NpmFixture.module(this.directory.resolve("shop"), false);
        assertEquals(Optional.of(held), SiblingModules.built(sibling, List.of(held)));
        held.setVersion("2");
        assertEquals(Optional.empty(), SiblingModules.built(sibling, List.of(held)));
        held.setVersion("1");
        held.setArtifactId("store");
        assertEquals(Optional.empty(), SiblingModules.built(sibling, List.of(held)));
        held.setArtifactId("shop");
        held.setGroupId("org.example");
        assertEquals(Optional.empty(), SiblingModules.built(sibling, List.of(held)));
    }

    @Test
    void saysWhichInventoryOfTheProductOrASiblingIsUnusable() {
        MavenProject stale = NpmFixture.module(this.directory.resolve("shop"), false);
        MavenProject product = this.product();
        String reason = "com.example:shop:pom:1 node project web has no npm inventory";
        assertEquals(List.of(reason), SiblingModules.unusable(product, List.of(product, stale)));
        assertEquals(List.of(), SiblingModules.unusable(product, List.of(product)), "a published sibling is complete");
        assertEquals(List.of(reason), SiblingModules.unusable(stale, List.of(stale)));
    }

    private MavenProject product() {
        MavenProject product = ShippedFixtures.project(ShippedFixtures.module(this.directory), new Plugin());
        product.setArtifacts(Set.of(this.artifact()));
        return product;
    }

    private Artifact artifact() {
        return ShippedFixtures.artifact("com.example:shop:1", this.directory.resolve("shop.jar"));
    }
}

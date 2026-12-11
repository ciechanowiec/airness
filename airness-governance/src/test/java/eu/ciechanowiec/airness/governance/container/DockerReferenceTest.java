package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Docker references retain their original spelling for replacement advice while exposing Docker Hub
 * repository coordinates to the registry client.
 */
class DockerReferenceTest {

    private static final String DIGEST = "sha256:" + "a".repeat(64);

    @Test
    void acceptsDockerHubHostAliases() {
        DockerReference reference = DockerReference.from(
            new DeclaredContainerImage(
                "scanner.image", "registry-1.docker.io/example/scanner:1.2.3@" + DIGEST
            )
        );

        assertEquals("example", reference.namespace());
        assertEquals("scanner", reference.repository());
        assertEquals("registry-1.docker.io/example/scanner:1.2.3", reference.tagged());
        assertEquals(
            "registry-1.docker.io/example/scanner:2.0.0@" + DIGEST,
            reference.pinned("2.0.0", DIGEST)
        );
    }

    @Test
    void acceptsTheDockerIoAlias() {
        DockerReference reference = DockerReference.from(
            new DeclaredContainerImage("scanner.image", "docker.io/example/scanner:1.2@" + DIGEST)
        );
        assertEquals("example/scanner", reference.namespace() + '/' + reference.repository());
    }

    @Test
    void separatesTheHostOfAnotherRegistry() {
        DockerReference reference = DockerReference.from(
            new DeclaredContainerImage("opentofu.image", "ghcr.io/opentofu/opentofu:1.13.11@" + DIGEST)
        );

        assertEquals(Optional.of("ghcr.io"), reference.host());
        assertEquals("opentofu", reference.namespace());
        assertEquals("opentofu", reference.repository());
        assertEquals("ghcr.io/opentofu/opentofu:1.13.11", reference.tagged());
    }

    @Test
    void keepsTheDeepRepositoryPathOfAHostedImage() {
        DockerReference reference = DockerReference.from(
            new DeclaredContainerImage("tool.image", "registry.example.com/team/group/tool:2.0@" + DIGEST)
        );

        assertEquals(Optional.of("registry.example.com"), reference.host());
        assertEquals("team/group/tool", reference.namespace() + '/' + reference.repository());
    }

    @Test
    void keepsDockerHubImagesWithoutAHost() {
        assertEquals(
            Optional.empty(),
            DockerReference.from(new DeclaredContainerImage("tool.image", "example/tool:1.0@" + DIGEST)).host()
        );
        assertEquals(
            Optional.empty(),
            DockerReference.from(new DeclaredContainerImage("tool.image", "docker.io/example/tool:1.0@" + DIGEST))
                .host()
        );
        assertEquals(
            Optional.empty(),
            DockerReference.from(
                new DeclaredContainerImage("tool.image", "registry-1.docker.io/example/tool:1.0@" + DIGEST)
            ).host()
        );
    }

    @Test
    void rejectsAHostedImageWithoutANamespace() {
        assertThrows(
            IllegalArgumentException.class,
            () -> DockerReference.from(new DeclaredContainerImage("tool.image", "ghcr.io/tool:1.0@" + DIGEST))
        );
    }

    @Test
    void rejectsAnUnpinnedOrUnnamespacedImage() {
        assertThrows(
            IllegalArgumentException.class,
            () -> DockerReference.from(new DeclaredContainerImage("scanner.image", "scanner:1.2"))
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> DockerReference.from(
                new DeclaredContainerImage("scanner.image", "scanner:1.2@" + DIGEST)
            )
        );
    }

    @Test
    void readsTheRegistryPartsOfAReferenceAProjectWrites() {
        assertAll(
            () -> assertEquals(
                new DockerReference("", "redis", "library", "redis", "7.4.1", ""),
                DockerReference.of(ImageReference.parse("docker.io/library/redis:7.4.1"), "7.4.1")
            ),
            () -> assertEquals(
                new DockerReference("", "bitnami/redis", "bitnami", "redis", "7.4.1", ""),
                DockerReference.of(ImageReference.parse("bitnami/redis:7.4.1"), "7.4.1")
            ),
            () -> assertEquals(
                new DockerReference("", "ghcr.io/example/oidc-mock", "example", "oidc-mock", "7.0.1", ""),
                DockerReference.of(ImageReference.parse("ghcr.io/example/oidc-mock:7.0.1"), "7.0.1")
            ),
            () -> assertEquals(
                new DockerReference("", "gcr.io/project/team/tool", "project", "team/tool", "1.0.0", ""),
                DockerReference.of(ImageReference.parse("gcr.io/project/team/tool:1.0.0"), "1.0.0")
            ),
            () -> assertEquals(
                new DockerReference("", "registry.test/tool", "", "tool", "1.0.0", ""),
                DockerReference.of(ImageReference.parse("registry.test/tool:1.0.0"), "1.0.0")
            )
        );
        DockerReference pinned = DockerReference.of(
            ImageReference.parse("quay.io/keycloak/keycloak:26.8.2@sha256:" + "a".repeat(64)), "26.8.2"
        );
        assertEquals("sha256:" + "a".repeat(64), pinned.digest());
        assertEquals(Optional.of("quay.io"), pinned.host());
    }
}

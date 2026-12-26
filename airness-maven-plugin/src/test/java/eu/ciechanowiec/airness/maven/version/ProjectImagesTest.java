package eu.ciechanowiec.airness.maven.version;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.container.NamedImage;
import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The update report reads every image the repository names, each with the file and line that name it: the
 * Dockerfiles, compose files, workflows, shell scripts and Azure Pipelines definitions of the working tree, the
 * Testcontainers references of the Java sources, and the services wrapper of a declared node project, the constant it
 * imports from a module beside it included.
 */
class ProjectImagesTest {

    @TempDir
    private Path root;

    @Test
    void readsEveryImageTheRepositoryNamesWithItsLocation() {
        this.writeContainerFiles();
        this.writeSources();
        FixtureGit.run(this.root, "init", "--quiet");

        List<NamedImage> images = ProjectImages.from(
            this.root, List.of(this.root.resolve("app/src/test/java")), List.of(this.root.resolve("web"))
        );

        assertEquals(
            List.of(
                new NamedImage("node:26.8.2-alpine", "Dockerfile:1"),
                new NamedImage("ghcr.io/example-org/oidc-mock:7.0.1", "compose.yaml:3 (service oidc)"),
                new NamedImage("postgres:18.1", ".github/workflows/ci.yml:5"),
                new NamedImage("valkey/valkey:9.0", "cache.sh:2"),
                new NamedImage("alpine:3.24", "azure-pipelines.yml:3"),
                new NamedImage("ghcr.io/example-org/oidc-mock:7.0.1", "app/src/test/java/sample/OidcIT.java:6"),
                new NamedImage("quay.io/keycloak/keycloak:26.8.2", "web/scripts/with-services.ts:3")
            ),
            images,
            "a script outside every declared node project is not read"
        );
    }

    // A Dockerfile whose second stage builds on its first, a compose service and a workflow service container.
    private void writeContainerFiles() {
        this.write("Dockerfile", "FROM --platform=linux/amd64 node:26.8.2-alpine AS build\nFROM build\n");
        this.write(
            "compose.yaml", """
                services:
                  oidc:
                    image: ghcr.io/example-org/oidc-mock:7.0.1
                """
        );
        this.write("cache.sh", "#!/bin/sh\ndocker run --rm valkey/valkey:9.0\n");
        this.write("azure-pipelines.yml", "jobs:\n  - job: verify\n    container: alpine:3.24\n");
        this.write(
            ".github/workflows/ci.yml", """
                jobs:
                  verify:
                    services:
                      db:
                        image: postgres:18.1
                """
        );
    }

    // A Testcontainers reference, a services wrapper that imports its image from a module beside it, and a wrapper
    // outside every declared node project.
    private void writeSources() {
        this.write(
            "app/src/test/java/sample/OidcIT.java", """
                package sample;

                import org.testcontainers.utility.DockerImageName;

                class OidcIT {
                    static final DockerImageName OIDC = DockerImageName.parse("ghcr.io/example-org/oidc-mock:7.0.1");
                }
                """
        );
        this.write(
            "web/scripts/with-services.ts", """
                import { withServices } from '@airness/node/services'
                import { KEYCLOAK_IMAGE } from './keycloak'
                await withServices({ containers: [{ key: 'keycloak', image: KEYCLOAK_IMAGE }] })
                """
        );
        this.write(
            "web/scripts/keycloak.ts", "export const KEYCLOAK_IMAGE: string = 'quay.io/keycloak/keycloak:26.8.2'\n"
        );
        this.write(
            "other/with-services.ts",
            "import { withServices } from '@airness/node/services'\nawait withServices({ image: 'redis:7.2.5' })\n"
        );
    }

    @SneakyThrows
    private void write(String relative, String content) {
        Path file = this.root.resolve(relative);
        Files.createDirectories(Optional.ofNullable(file.getParent()).orElseThrow());
        Files.writeString(file, content);
    }
}

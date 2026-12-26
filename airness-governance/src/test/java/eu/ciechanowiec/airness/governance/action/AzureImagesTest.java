package eu.ciechanowiec.airness.governance.action;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Located;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The images a pipeline runs in are read in every form Azure DevOps takes, and the alias of a container resource, the
 * machine image of a pool and a value an expression decides are not.
 */
class AzureImagesTest {

    @Test
    void readsContainerResourcesAndJobContainers() {
        String pipeline = """
            resources:
              containers:
                - container: db
                  image: postgres:18-alpine # the database
                - { container: cache, image: 'valkey/valkey:9.0' }
            jobs:
              - job: build
                container: node:26.15.1-alpine
              - job: test
                container:
                  image: "localhost:5000/tools/build:2.1"
            """;
        assertEquals(
            List.of(
                new Located<>(4, "postgres:18-alpine"), new Located<>(5, "valkey/valkey:9.0"),
                new Located<>(8, "node:26.15.1-alpine"), new Located<>(11, "localhost:5000/tools/build:2.1")
            ),
            AzureImages.in(pipeline)
        );
    }

    @Test
    void passesOverAliasesPoolsAndExpressions() {
        String pipeline = """
            pool:
              vmImage: ubuntu-26.04
              image: windows-2025
            jobs:
              - job: build
                container: db
                # image: postgres:17
                services: { cache: cache }
              - job: deploy
                container: $(registry)/app:$(tag)
              - job: other
                container: ${{ parameters.image }}
            """;
        assertEquals(List.of(), AzureImages.in(pipeline));
    }
}

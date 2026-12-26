package eu.ciechanowiec.airness.governance.blocklist;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Every shell script, workflow and Azure Pipelines definition is read for the images it names, and the blocklist
 * judges them as it judges the image of a compose file.
 */
class ScriptAndPipelineImagesTest {

    @Test
    void readsScriptsWorkflowsAndPipelines() {
        Path root = new GitFixture("script-images")
            .write("db.sh", "docker run postgres:18\n")
            .write("tools/start", "#!/usr/bin/env bash\ndocker run valkey/valkey:9.0\n")
            .write("notes.txt", "docker run mysql:8.4\n")
            .write(".github/workflows/ci.yml", "jobs:\n  a:\n    steps:\n      - run: docker pull mariadb:11.8\n")
            .write(
                "azure-pipelines.yml", """
                    jobs:
                      - job: a
                        container: node:26.15.1
                        steps:
                          - bash: |
                              docker run alpine:3.24
                    """
            ).root();
        assertEquals(
            List.of(
                new NamedImage("postgres:18", "db.sh:1"), new NamedImage("valkey/valkey:9.0", "tools/start:2"),
                new NamedImage("mariadb:11.8", ".github/workflows/ci.yml:4"),
                new NamedImage("node:26.15.1", "azure-pipelines.yml:3"),
                new NamedImage("alpine:3.24", "azure-pipelines.yml:6")
            ),
            ScriptAndPipelineImages.in(root)
        );
    }

    @Test
    void refusesABlockedOrMovingImageAScriptPulls() {
        Path root = new GitFixture("script-images-refused")
            .write("cache.sh", "docker run redis:8.0\n")
            .write("documents.sh", "docker run mongo:latest\ndocker pull postgres:latest\ndocker run app:latest\n")
            .write("azure-pipelines.yml", "jobs:\n  - job: a\n    container: postgres:latest\n")
            .root();
        List<String> offences = new RepositoryBlocklistCheck(root, "OpenJDK Runtime Environment")
            .findings().getFirst().offences();
        assertAll(
            () -> assertEquals(4, offences.size(), offences::toString),
            () -> assertTrue(offences.stream().anyMatch(line -> line.contains("cache.sh:1")), offences::toString),
            () -> assertTrue(
                offences.stream().noneMatch(line -> line.contains("documents.sh:3")),
                "a build may have left the image a script runs under latest"
            ),
            () -> assertTrue(
                offences.stream().anyMatch(line -> line.contains("azure-pipelines.yml:3")), offences::toString
            )
        );
    }
}

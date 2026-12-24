package eu.ciechanowiec.airness.governance.action;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A pipeline is known by its name, and a template by the definition that includes it, however the include is written.
 */
class AzureDefinitionsTest {

    private static final String PIPELINE = "azure-pipelines.yml";
    private static final String STEPS = "steps:\n  - script: make\n";

    private static List<String> named(Path root, Collection<Path> files) {
        return files.stream().map(file -> root.relativize(file).toString()).toList();
    }

    @Test
    void findsEveryPipelineByItsName() {
        Path root = new GitFixture("azure-names")
            .write(PIPELINE, STEPS)
            .write("azure-pipelines-deploy.yml", STEPS)
            .write("ci/azure-pipelines.release.yaml", STEPS)
            .write("my-azure-pipelines.yml", STEPS)
            .write("azure-pipelines-notes.md", STEPS)
            .root();
        AzureDefinitions definitions = AzureDefinitions.read(root);
        assertAll(
            () -> assertEquals(
                List.of("azure-pipelines-deploy.yml", PIPELINE, "ci/azure-pipelines.release.yaml"),
                named(root, definitions.pipelines())
            ),
            () -> assertEquals(List.of(), definitions.templates()),
            () -> assertEquals(List.of(), definitions.missing())
        );
    }

    @Test
    void followsEverySpellingOfAnIncludeFromTheFileThatWritesIt() {
        String pipeline = """
            extends:
              template: ci/base.yml
            jobs:
              - template: 'ci/quoted.yml'
              - template: "/ci/rooted.yml@self"   # from the root
              - { template: ci/flow.yml, parameters: { a: b } }
            """;
        Path root = new GitFixture("azure-includes")
            .write(PIPELINE, pipeline)
            .write("ci/base.yml", "steps:\n  - template: nested/deep.yml\n")
            .write("ci/nested/deep.yml", "steps:\n  - template: ../quoted.yml\n")
            .write("ci/quoted.yml", STEPS)
            .write("ci/rooted.yml", STEPS)
            .write("ci/flow.yml", STEPS)
            .write("ci/unrelated.yml", STEPS)
            .root();
        assertEquals(
            List.of("ci/base.yml", "ci/flow.yml", "ci/nested/deep.yml", "ci/quoted.yml", "ci/rooted.yml"),
            named(root, AzureDefinitions.read(root).templates())
        );
    }

    @Test
    void readsAnIncludedFileAsATemplateWhateverItsNameAndEveryFileOfTheTemplateDirectory() {
        Path root = new GitFixture("azure-roles")
            .write(PIPELINE, "steps:\n  - template: azure-pipelines-shared.yml\n")
            .write("azure-pipelines-shared.yml", STEPS)
            .write(".azure-pipelines/templates/build.yml", STEPS)
            .root();
        AzureDefinitions definitions = AzureDefinitions.read(root);
        assertAll(
            () -> assertEquals(List.of(PIPELINE), named(root, definitions.pipelines())),
            () -> assertEquals(
                List.of(".azure-pipelines/templates/build.yml", "azure-pipelines-shared.yml"),
                named(root, definitions.templates())
            )
        );
    }

    @Test
    void namesAnIncludeTheRepositoryDoesNotHoldAndPassesOneItDoesNotDecide() {
        String pipeline = """
            steps:
              - template: ci/gone.yml
              - template: shared.yml@templates
              - template: ${{ parameters.steps }}
              - template: ci/$(kind).yml
              # - template: ci/commented.yml
            """;
        Path root = new GitFixture("azure-missing").write(PIPELINE, pipeline).root();
        assertEquals(
            List.of("azure-pipelines.yml:2: names the template ci/gone.yml, which the repository does not hold"),
            AzureDefinitions.read(root).missing()
        );
    }

    @Test
    void endsOnDefinitionsThatIncludeEachOther() {
        Path root = new GitFixture("azure-cycle")
            .write(PIPELINE, "steps:\n  - template: ci/a.yml\n")
            .write("ci/a.yml", "steps:\n  - template: b.yml\n")
            .write("ci/b.yml", "steps:\n  - template: a.yml\n")
            .root();
        assertEquals(List.of("ci/a.yml", "ci/b.yml"), named(root, AzureDefinitions.read(root).templates()));
    }
}

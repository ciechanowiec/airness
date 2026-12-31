package eu.ciechanowiec.airness.maven.jq;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A program that belongs in a module is found in every place a repository keeps a shell script, at its own line.
 */
class InlineProgramsTest {

    private static final String LINES = ": the jq program spans lines";
    // The two script files, the three steps of the workflow and the action that run in Bash, and the pipeline's.
    private static final int SCRIPTS = 6;

    private static final String WORKFLOW = """
        jobs:
          build:
            defaults:
              run:
                shell: bash
            steps:
              - run: jq '.id' a.json
              - shell: /usr/bin/env bash -e {0}
                run: |
                  set -eu
                  jq '${{ inputs.filter }}
                    | .b' a.json
              - shell: pwsh
                run: |
                  jq '.a
                  | .b'
        """;

    private final Path root;

    InlineProgramsTest(@TempDir Path root) {
        this.root = root;
        FixtureGit.run(root, "init", "--quiet");
    }

    @Test
    void readsScriptFilesWorkflowsActionsAndPipelines() {
        this.write("release.sh", "set -eu\njq '.a\n| .b' a.json\n");
        this.write("bin/notes", "#!/usr/bin/env bash\njq '.a\n| .b' a.json\n");
        this.write(".github/workflows/ci.yml", WORKFLOW);
        this.write(
            ".github/actions/notes/action.yml", """
                runs:
                  using: composite
                  steps:
                    - shell: bash
                      run: "jq 'def a: 1; a' a.json"
                """
        );
        this.write(
            "azure-pipelines.yml", """
                steps:
                  - bash: |
                      jq "$(filter)
                        | .b" a.json
                """
        );
        this.write(".github/workflows/broken.yml", "jobs: [\n");
        this.write(".github/workflows/keys.yml", "? [run]\n: jq\n");
        InlinePrograms programs = new InlinePrograms(this.root);
        assertAll(
            () -> assertEquals(
                List.of(
                    "bin/notes:2" + LINES, "release.sh:2" + LINES,
                    ".github/actions/notes/action.yml:5: the jq program defines a function",
                    ".github/workflows/ci.yml:11" + LINES, "azure-pipelines.yml:3" + LINES
                ),
                programs.findings().offences()
            ),
            () -> assertEquals(SCRIPTS, programs.scanned(), "a step in another shell carries no shell script")
        );
    }

    @SneakyThrows
    private void write(String path, String text) {
        Path file = this.root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}

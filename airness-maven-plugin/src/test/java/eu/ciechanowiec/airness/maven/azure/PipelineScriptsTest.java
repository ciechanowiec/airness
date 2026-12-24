package eu.ciechanowiec.airness.maven.azure;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Every shell script a definition carries is found, at its line, and nothing that is no shell script is.
 */
class PipelineScriptsTest {

    private static List<String> texts(boolean windows, String yaml) {
        return new PipelineScripts(windows).of(PipelineFixture.document(yaml)).stream()
            .map(InlineScript::text).map(String::strip).toList();
    }

    @Test
    void findsTheScriptOfEveryStepAndTaskThatRunsInBash() {
        String yaml = """
            jobs:
              - job: a
                steps:
                  - script: one
                  - bash: two
                  - ${{ if parameters.x }}:
                      - bash: three
                  - task: Bash@3
                    inputs: { targetType: inline, script: four }
                  - task: AzureCLI@2
                    inputs: { scriptType: bash, scriptLocation: inlineScript, inlineScript: five }
                  - task: AWSShellScript@1
                    inputs: { scriptType: inline, inlineScript: six }
              - deployment: b
                strategy:
                  runOnce:
                    deploy:
                      steps:
                        - script: seven
            """;
        assertEquals(List.of("one", "two", "three", "four", "five", "six", "seven"), texts(false, yaml));
    }

    @Test
    void passesOverWhatIsNoShellScript() {
        String yaml = """
            variables:
              script: a
            steps:
              - pwsh: Get-Date
              - task: PowerShell@2
                inputs: { targetType: inline, script: Get-Date }
              - task: AzureCLI@2
                inputs: { scriptType: pscore, inlineScript: Get-Date }
              - task: Bash@3
                inputs: { targetType: filePath, filePath: run.sh }
              - checkout: self
                env: { bash: b }
              - script: ''
            """;
        assertEquals(List.of(), texts(false, yaml));
    }

    @Test
    void readsAScriptStepAsAShellScriptUnlessItsPoolRunsWindows() {
        String yaml = """
            jobs:
              - job: windows
                pool: { vmImage: windows-2025 }
                steps:
                  - script: one
                  - bash: two
              - job: demanding
                pool: { name: own, demands: [Agent.OS -equals Windows_NT] }
                steps:
                  - script: three
              - job: linux
                pool: { name: own }
                steps:
                  - script: four
              - job: unknown
                pool: { vmImage: $(image) }
                steps:
                  - script: five
            """;
        assertAll(
            () -> assertEquals(List.of("two", "four"), texts(true, yaml), "a repository that names Windows"),
            () -> assertEquals(List.of("two", "four", "five"), texts(false, yaml), "one that names none"),
            () -> assertTrue(PipelineScripts.namesWindows(yaml)),
            () -> assertFalse(PipelineScripts.namesWindows("pool: { vmImage: ubuntu-26.04 }"))
        );
    }

    @Test
    void placesEachLineOfABlockAndTheStartOfAnyOtherScript() {
        String yaml = """
            steps:
              - bash: |
                  set -e
                  make
              - bash: make all
              - bash: >
                  a
                  b
            """;
        List<InlineScript> scripts = new PipelineScripts(false).of(PipelineFixture.document(yaml));
        assertAll(
            () -> assertEquals(3, scripts.getFirst().at(1)),
            () -> assertEquals(4, scripts.getFirst().at(2)),
            () -> assertEquals(5, scripts.get(1).at(1)),
            () -> assertEquals(6, scripts.getLast().at(2))
        );
    }

    @Test
    void masksWhatAzureReplacesBeforeTheShellStartsAndKeepsItsLength() {
        InlineScript script = new InlineScript(
            1, true, "cd $(Build.SourcesDirectory) && echo ${{ parameters.a }} $(name) $(date +%s) $((1 + 1)) ${HOME}"
        );
        String masked = script.masked();
        assertAll(
            () -> assertEquals(script.text().length(), masked.length()),
            () -> assertEquals(
                "cd _________________________ && echo ___________________ _______ $(date +%s) $((1 + 1)) ${HOME}",
                masked
            )
        );
    }
}

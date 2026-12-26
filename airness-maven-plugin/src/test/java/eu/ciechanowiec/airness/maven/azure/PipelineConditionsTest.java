package eu.ciechanowiec.airness.maven.azure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Located;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A condition that replaces the default one says which status of the run it goes on under, and one that says so in any
 * spelling Azure DevOps reads passes.
 */
class PipelineConditionsTest {

    private static final PipelineConditions CONDITIONS = new PipelineConditions(
        PipelineSchema.shipped().conditional()
    );

    private static List<Integer> lines(String yaml) {
        return CONDITIONS.of(PipelineFixture.document(yaml)).stream().map(Located::line).toList();
    }

    private static String step(String condition) {
        return "steps:\n  - script: make\n    condition: " + condition + '\n';
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "eq(variables['Build.Reason'], 'Schedule')",
            "and(ne(variables['Build.Reason'], 'Schedule'), ne('${{ parameters.colour }}', 'green'))",
            "ne('${{ coalesce(parameters.colour, 'blue') }}', 'green')",
            "ne(variables.colour, 'it''s always() green')",
            "eq(variables.failed, 'true')",
            "eq(variables['always'], 'true')",
            "eq(variables.colour, 'succeeded()')",
            "eq(dependencies.paint.outputs['mix.result'], 'green')",
            "eq(dependencies.paint.outputs['mix.colour'], 'green')",
            "eq(stageDependencies.paint.mix.outputs['stir.result'], 'green')",
            "eq(variables['dependencies.paint.result'], 'green')",
            "eq(dependencies['${{ replace(parameters.room, '-', '_') }}'].outputs['mix.result'], 'green')",
            "eq(dependencies.paint.outputs['${{ replace(parameters.room, '-', '_') }}.result'], 'green')",
            "eq(variables['Agent.JobStatusNote'], 'green')",
            "true"
        }
    )
    void reportsAConditionThatNamesNoStatus(String condition) {
        assertEquals(List.of(3), lines(step(condition)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "succeeded()",
            "succeededOrFailed()",
            "failed()",
            "always()",
            "not(canceled())",
            "and(succeeded(), eq(variables.colour, 'green'))",
            "and(eq(variables.colour, 'green'), Succeeded ('paint'))",
            "or(eq(variables.colour, 'it''s green'), failed('paint', 'mix'))",
            "in(variables['Agent.JobStatus'], 'Succeeded', 'Failed')",
            "in(variables[ 'agent.jobstatus' ], 'Succeeded')",
            "in(dependencies.paint.result, 'Succeeded', 'Skipped')",
            "in(dependencies['paint']['result'], 'Succeeded')",
            "in(dependencies['paint-it'].result, 'Succeeded')",
            "in(stageDependencies.paint.mix.result, 'Skipped')",
            "in(dependencies['${{ replace(parameters.room, '-', '_') }}'].result, 'Succeeded')",
            "in(dependencies['paint_${{ replace(parameters.room, '-', '_') }}']['result'], 'Succeeded')",
            "in(stageDependencies['${{ parameters.outputs.stage }}'].mix.result, 'Succeeded')",
            "containsValue(dependencies.*.result, 'Failed')"
        }
    )
    void passesAConditionThatNamesAStatus(String condition) {
        assertEquals(List.of(), lines(step(condition)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "false",
            "False",
            "",
            "${{ parameters.condition }}",
            "and(${{ parameters.guard }}, eq(variables.colour, 'green'))"
        }
    )
    void passesWhatNeverRunsAndWhatOnlyTheExpansionShows(String condition) {
        assertEquals(List.of(), lines(step(condition)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "stage", "job", "deployment", "phase", "task", "script", "bash", "pwsh", "powershell", "checkout",
            "download", "downloadBuild", "getPackage", "upload", "publish", "reviewApp"
        }
    )
    void readsTheConditionOfEveryKindOfStageJobAndStep(String kind) {
        assertEquals(List.of(2), lines("- " + kind + ": paint\n  condition: eq(variables.colour, 'green')\n"));
    }

    @Test
    void findsConditionsAtEveryDepthAndInsideTheBranchesOfAnExpression() {
        String yaml = """
            stages:
              - stage: paint
                condition: eq(variables.colour, 'green')
                jobs:
                  - deployment: wall
                    condition: eq(variables.colour, 'green')
                    strategy:
                      runOnce:
                        on:
                          failure:
                            steps:
                              - bash: make clean
                                condition: eq(variables.colour, 'green')
                  - ${{ if parameters.fence }}:
                      - job: fence
                        ${{ if parameters.coloured }}:
                          condition: eq(variables.colour, 'green')
                        ${{ else }}:
                          condition: eq(variables.colour, 'grey')
            """;
        assertEquals(List.of(3, 6, 13, 17, 19), lines(yaml));
    }

    @Test
    void readsTheConditionOfAnItemWhoseKeysAnExpressionPutsThere() {
        String yaml = """
            jobs:
              - ${{ each job in parameters.jobs }}:
                  - ${{ each pair in job }}:
                      ${{ pair.key }}: ${{ pair.value }}
                    condition: eq(variables.colour, 'green')
              - ${{ insert }}: ${{ parameters.job }}
                condition: eq(variables.colour, 'green')
              - ${{ insert }}: ${{ parameters.job }}
                condition: and(succeeded(), eq(variables.colour, 'green'))
            """;
        assertEquals(List.of(5, 7), lines(yaml));
    }

    @Test
    void readsAConditionWrittenOverSeveralLines() {
        String yaml = """
            steps:
              - script: make
                condition: |
                  and
                  (
                    eq(variables.colour, 'green'),
                    ne(variables.size, 'small')
                  )
              - script: make
                condition: >-
                  and(succeeded
                  (), eq(variables.colour, 'green'))
            """;
        List<Located<String>> found = CONDITIONS.of(PipelineFixture.document(yaml));
        assertEquals(1, found.size(), found::toString);
        assertEquals(3, found.getFirst().line());
        assertTrue(
            found.getFirst().value().startsWith(
                "the condition and ( eq(variables.colour, 'green'), ne(variables.size, 'small') ) names no status"
            ), found::toString
        );
    }

    @Test
    void passesOverAKeyOfThatNameThatIsNoConditionOfAStep() {
        String yaml = """
            parameters:
              - name: condition
                type: string
                default: eq(variables.colour, 'green')
            variables:
              condition: eq(variables.colour, 'green')
            steps:
              - template: paint.yml
                parameters:
                  condition: eq(variables.colour, 'green')
              - task: Vendor.Tool@3
                inputs:
                  rules:
                    - task: paint
                      condition: eq(variables.colour, 'green')
                env:
                  condition: eq(variables.colour, 'green')
              - script: make
                condition: [eq, green]
            """;
        assertEquals(List.of(), lines(yaml));
    }

    @Test
    void readsTheStepsATemplateTakesAsAParameter() {
        String yaml = """
            parameters:
              - name: extra
                type: stepList
                default:
                  - script: make
                    condition: eq(variables.colour, 'green')
            jobs:
              - template: paint.yml
                parameters:
                  before:
                    - script: make
                      condition: eq(variables.colour, 'green')
            """;
        assertEquals(List.of(6, 12), lines(yaml));
    }
}

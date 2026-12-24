package eu.ciechanowiec.airness.maven.azure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Located;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A definition Azure DevOps reads passes, its expressions, its templates and the tasks of its organization included,
 * and a finding names the line and what belongs there.
 */
class PipelineSchemaTest {

    private static final PipelineSchema SCHEMA = PipelineSchema.shipped();

    private static List<Located<String>> pipeline(String yaml) {
        return SCHEMA.pipeline(PipelineFixture.document(yaml));
    }

    private static List<Located<String>> template(String yaml) {
        return SCHEMA.template(PipelineFixture.document(yaml));
    }

    private static Located<String> only(List<Located<String>> problems) {
        assertEquals(1, problems.size(), problems::toString);
        return problems.getFirst();
    }

    @Test
    void passesAPipelineOfStagesWithEveryKindOfStep() {
        String yaml = """
            name: $(Date:yyyyMMdd)
            trigger:
              branches:
                include: [main]
            pr: none
            parameters:
              - name: level
                type: string
                default: full
                values: [full, delta]
            variables:
              - group: shared
              - name: region
                value: eu-central-1
            stages:
              - stage: verify
                jobs:
                  - job: build
                    timeoutInMinutes: 60
                    pool:
                      vmImage: ubuntu-26.04
                    strategy:
                      matrix:
                        fast: { level: delta }
                    steps:
                      - checkout: self
                        fetchDepth: 1
                      - bash: make
                        displayName: Make
                        continueOnError: True
                      - task: Vendor.Custom.Tool@3
                        inputs:
                          anything: goes
                      - publish: target
                        artifact: reports
                  - deployment: deploy
                    environment: dev
                    strategy:
                      runOnce:
                        deploy:
                          steps:
                            - script: ./deploy.sh
            """;
        assertEquals(List.of(), pipeline(yaml));
    }

    @Test
    void readsWhatTheBranchesOfAnExpressionHoldAsIfItStoodThere() {
        String yaml = """
            jobs:
              - job: build
                ${{ if eq(variables.hosted, true) }}:
                  pool: { vmImage: ubuntu-26.04 }
                ${{ else }}:
                  pool: { name: own }
                variables:
                  ${{ each pair in parameters.extra }}:
                    ${{ pair.key }}: ${{ pair.value }}
                timeoutInMinutes: ${{ parameters.minutes }}
                strategy: ${{ parameters.strategy }}
                steps:
                  - ${{ if parameters.lint }}:
                      - script: make lint
                      - ${{ each tool in parameters.tools }}:
                          - script: make ${{ tool }}
                  - ${{ parameters.steps }}
                  - ${{ if parameters.last }}:
                      script: make last
            """;
        assertEquals(List.of(), pipeline(yaml));
    }

    @Test
    void namesAnUnknownKeyOfAStepWithItsLineInsideABranchToo() {
        String yaml = """
            steps:
              - ${{ if parameters.lint }}:
                  - bash: make
                    displayNam: Make
            """;
        Located<String> problem = only(pipeline(yaml));
        assertEquals(4, problem.line());
        assertTrue(
            problem.value().startsWith("holds the unknown key displayNam; the keys here are bash, condition"),
            problem.value()
        );
    }

    @Test
    void namesTheKeysThatSayWhatAStepIsWhenItHoldsNone() {
        Located<String> problem = only(pipeline("steps:\n  - scrpt: make\n"));
        assertEquals(2, problem.line());
        assertTrue(
            problem.value().startsWith("holds none of the keys that say what it is: task, script,"), problem.value()
        );
    }

    @Test
    void namesTheValuesAKeyTakes() {
        assertEquals(
            new Located<>(3, "holds maybe, which is none of true, y, yes, on, false, n, no, off"),
            only(pipeline("steps:\n  - script: make\n    enabled: maybe\n"))
        );
    }

    @Test
    void namesAListWhereAMappingGoesAndAMappingWhereAListGoes() {
        assertEquals(new Located<>(2, "holds a mapping where a list goes"), only(pipeline("steps:\n  script: make\n")));
        assertEquals(
            new Located<>(3, "holds a list where a value goes"), only(pipeline("steps:\n  - script:\n      - make\n"))
        );
    }

    @Test
    void namesANameThatIsNone() {
        Located<String> problem = only(pipeline("jobs:\n  - job: build it\n    steps: []\n"));
        assertEquals(new Located<>(2, "holds build it, which does not match ^[-_A-Za-z0-9]*$"), problem);
    }

    @Test
    void refusesAPipelineThatRunsNothing() {
        assertEquals(1, only(pipeline("trigger: none\n")).line());
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "variables:\n  a: b\n",
            "variables:\n  - name: a\n    value: b\n",
            "parameters:\n  - name: extra\n    type: stepList\n    default: []\nsteps:\n  - ${{ parameters.extra }}\n",
            "parameters:\n  legacy: ''\njobs:\n  - job: a\n    steps:\n      - script: make\n",
            "stages:\n  - stage: a\n    jobs: []\n",
            "resources:\n  repositories: []\nsteps:\n  - script: make\n",
            "steps:\n  - script: make\n    env: ${{ parameters.env }}\n"
        }
    )
    void passesEveryKindOfTemplate(String yaml) {
        assertEquals(List.of(), template(yaml));
    }

    @Test
    void refusesInATemplateWhatItRefusesInAPipeline() {
        assertEquals(3, only(template("steps:\n  - script: make\n    displayNam: Make\n")).line());
    }
}

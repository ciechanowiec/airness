package eu.ciechanowiec.airness.maven.azure;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * What the branches of a template expression hold is read as if it stood where the expression does.
 */
class PipelineNodesTest {

    private static MappingNode mapping(String yaml) {
        return (MappingNode) PipelineFixture.document(yaml);
    }

    private static List<String> keys(String yaml) {
        return PipelineNodes.entries(mapping(yaml)).stream().map(PipelineNodes::key).toList();
    }

    private static List<String> items(String yaml) {
        return PipelineNodes.items((SequenceNode) PipelineFixture.document(yaml)).stream()
            .map(PipelineNodesTest::shown).toList();
    }

    private static String shown(Node item) {
        return item instanceof MappingNode mapping
            ? String.join(",", PipelineNodes.entries(mapping).stream().map(PipelineNodes::key).toList())
            : PipelineNodes.text(item);
    }

    @Test
    void readsTheKeysOfEveryBranchAndLeavesOutAComputedOne() {
        String yaml = """
            a: 1
            ${{ if x }}:
              b: 1
              ${{ else }}:
                c: 1
            ${{ insert }}: ${{ parameters.more }}
            ${{ parameters.name }}:
              d: 1
            """;
        assertEquals(List.of("a", "b", "c"), keys(yaml));
    }

    @Test
    void isOpenWhereAnExpressionAddsKeysNothingNames() {
        assertAll(
            () -> assertFalse(PipelineNodes.open(mapping("a: 1\n"))),
            () -> assertFalse(PipelineNodes.open(mapping("${{ if x }}:\n  a: 1\n"))),
            () -> assertTrue(PipelineNodes.open(mapping("${{ insert }}: ${{ parameters.more }}\n"))),
            () -> assertTrue(PipelineNodes.open(mapping("${{ parameters.name }}:\n  a: 1\n"))),
            () -> assertTrue(PipelineNodes.open(mapping("${{ if x }}:\n  ${{ insert }}: ${{ parameters.more }}\n")))
        );
    }

    @Test
    void readsTheItemsOfEveryBranch() {
        String yaml = """
            - one: 1
            - ${{ if x }}:
                - two: 1
                - ${{ elseif y }}:
                    - three: 1
              ${{ else }}:
                - four: 1
            - ${{ if z }}:
                five: 1
            - ${{ if w }}: ${{ parameters.steps }}
            - ${{ parameters.step }}
            - {}
            """;
        assertEquals(List.of("one", "two", "three", "four", "five", "${{ parameters.step }}", ""), items(yaml));
    }

    @Test
    void findsAValueByItsKeyInAnyLetterCase() {
        MappingNode inputs = mapping("targetType: inline\n? [a, b]\n: list\n");
        assertAll(
            () -> assertEquals("inline", PipelineNodes.value(inputs, "TARGETTYPE").map(PipelineNodes::text).orElse("")),
            () -> assertTrue(PipelineNodes.value(inputs, "script").isEmpty())
        );
    }
}

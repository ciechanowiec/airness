package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A shade configuration keeps every inherited exclude, whatever the project adds to it.
 */
class ShadeFilterCheckTest {

    @Test
    void acceptsAConfigurationThatKeepsTheInheritedExcludesAndAddsItsOwn() {
        List<String> appended = new ArrayList<>(ForeignFiles.excludes());
        appended.add("ai/onnxruntime/native/win-x64/**");
        assertEquals(List.of(), offences(Map.of("execution repackage", appended)));
    }

    /*
     * A project filter merged over the inherited one element by element replaces the first patterns, and one that
     * replaces the filter whole leaves none of them.
     */
    @Test
    void namesEachConfigurationThatDropsAnInheritedExclude() {
        List<String> merged = new ArrayList<>(ForeignFiles.excludes());
        merged.set(0, "META-INF/*.SF");
        assertEquals(
            List.of(
                "execution repackage: its filters leave in LICENSE* and 0 more of the inherited excludes; declare"
                    + " <filters combine.children=\"append\"> so the project's filters add to the inherited one",
                "plugin configuration: its filters leave in LICENSE* and %d more of the inherited excludes; declare"
                    .formatted(ForeignFiles.excludes().size() - 1)
                    + " <filters combine.children=\"append\"> so the project's filters add to the inherited one"
            ),
            offences(
                Map.of("plugin configuration", List.of("module-info.class"), "execution repackage", merged)
            )
        );
    }

    @Test
    void acceptsAModuleThatDoesNotShade() {
        assertEquals(List.of(), offences(Map.of()));
    }

    private static List<String> offences(Map<String, List<String>> excludes) {
        return new ShadeFilterCheck(excludes).findings().stream().map(Findings::offences).flatMap(List::stream)
            .toList();
    }
}

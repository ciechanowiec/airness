package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The preflight reads the resource roots a project declares through their effective filters: a file a filter leaves
// out is no input, and a file one selects is.
@Tag("repository")
@ResourceLock("repository")
class FilteredBuildInputsTest {

    private static final String VALIDATE = "validate";

    private static final String EXCLUDED = """
        Excluded resource
        """;

    private static final String EXCLUDED_TEST = """
        Excluded test resource
        """;

    private static final String SELECTED = """
        Selected resource
        """;

    private static final String INPUT_BUILD = """
            <build>
                <resources>
                    <resource>
                        <directory>custom</directory>
                        <includes>
                            <include>**/*.mjs</include>
                        </includes>
                    </resource>
                </resources>
                <testResources>
                    <testResource>
                        <directory>custom-tests</directory>
                        <excludes>
                            <exclude>build/**</exclude>
                        </excludes>
                    </testResource>
                </testResources>
            </build>
        """;

    @Test
    void effectiveResourceFiltersExcludeIgnoredNonInputs() {
        assertEquals(0, Run.FILTERED.status(), Run.FILTERED::toString);
    }

    @Test
    void customResourceRootsRemainGoverned() {
        assertEquals(1, Run.CUSTOM.status(), Run.CUSTOM::toString);
    }

    @Test
    void customInputPathIsReported() {
        assertTrue(Run.CUSTOM.matches("custom/build/selected[.]mjs"), Run.CUSTOM::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = RepositoryFixtures.withInputBuild(
            Consumer.copy("filtered-build-inputs").write("custom/build/local.txt", EXCLUDED)
                .write("custom-tests/build/local.txt", EXCLUDED_TEST),
            INPUT_BUILD
        );
        private static final Execution FILTERED = CONSUMER.maven("inputs_filtered", VALIDATE);
        private static final Execution CUSTOM = CONSUMER.write("custom/build/selected.mjs", SELECTED)
            .maven("inputs_custom", VALIDATE);
    }
}

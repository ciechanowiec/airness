package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import eu.ciechanowiec.airness.it.NpmRegistry;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// An unformatted Java source and an unformatted stylesheet fail the formatting check, and the format profile rewrites
// both so the same phase then passes.
@Tag("repository")
@ResourceLock("repository")
class FormattingStateTest {

    private static final String UNFORMATTED = "Incorrectly formatted file|Java sources that do not match";
    private static final String PROCESS_RESOURCES = "process-resources";

    private static final String FORMATTING = """
        package org.sample;
        final class Formatting { static String value(){return "value";} }
        """;

    private static final String STYLE = """
        .pill {
        color : red ;
             background:blue}
        """;

    private static final String PACKAGE = """
        {
          "name": "formatting-state",
          "private": true,
          "license": "LicenseRef-Proprietary",
          "devDependencies": { "@airness/node": "@AIRNESS_VERSION@" },
          "airness": { "sourceRoots": ["src/main/resources/static"] }
        }
        """;

    @Test
    void unformattedSourceOrStylesheetIsRejected() {
        assertEquals(1, Run.BEFORE.status(), Run.BEFORE::toString);
    }

    @Test
    void theCheckNamesFormattingRatherThanCompilation() {
        assertTrue(Run.BEFORE.matches(UNFORMATTED), Run.BEFORE::toString);
    }

    @Test
    void theInstalledFormatProfileReformatsBothKinds() {
        assertEquals(0, Run.WRITE.status(), Run.WRITE::toString);
    }

    @Test
    void theRewrittenConsumerThenPassesTheSamePhase() {
        assertEquals(0, Run.AFTER.status(), Run.AFTER::toString);
    }

    @Test
    void noStaleFormatterFindingSurvivesTheWrite() {
        assertFalse(Run.AFTER.matches(UNFORMATTED), Run.AFTER::toString);
    }

    /**
     * The builds every test reads, run once and in this order, each on what the one before it left, when the first
     * test reaches them.
     */
    private static final class Run {

        // A stylesheet a Java module serves belongs to a frontend tooling project, and the module itself is one here.
        // It holds the lockfile every declared project must have, since node-dependencies refuses one without, and it
        // declares @airness/node, as every node project does, whose formatters the format profile runs in it.
        private static final Consumer CONSUMER = installed(
            NodeProjectSteps.declareNodeProjects(
                Consumer.copy("formatting-state").write("src/main/java/org/sample/Formatting.java", FORMATTING)
                    .write("src/main/resources/static/style.css", STYLE),
                ".", ""
            ).write("package.json", PACKAGE)
        ).prepare("formatting_assets", "--quiet", "airness:assets-sync");
        private static final Execution BEFORE = CONSUMER.maven("formatting_before", PROCESS_RESOURCES);
        private static final Execution WRITE = CONSUMER.maven(
            "formatting_write", PROCESS_RESOURCES, "-Pformat", "-Dairness.enforce=false"
        );
        private static final Execution AFTER = CONSUMER.maven("formatting_after", PROCESS_RESOURCES);

        @SneakyThrows
        private static Consumer installed(Consumer consumer) {
            NpmRegistry.shared().install(consumer);
            return consumer;
        }
    }
}

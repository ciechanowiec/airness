package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A Java source and a runtime resource under a path git ignores never reach a checkout, so the preflight refuses
// them, report-only included, until they are tracked.
@Tag("repository")
@ResourceLock("repository")
class IgnoredBuildInputsTest {

    private static final String JAVA_INPUT = "src/main/java/org/sample/build/Local.java";
    private static final String RESOURCE_INPUT = "src/main/resources/vendor/build/viewer.mjs";
    private static final String VALIDATE = "validate";

    private static final String LOCAL = """
        package org.sample.build; class Local {}
        """;

    private static final String VIEWER = """
        export const viewer = true;
        """;

    private static final String UNTRACKED = """
        New untracked resource
        """;

    private static final String MISSING = """
        Another local module
        """;

    @Test
    void ignoredJavaAndRuntimeResourcesFailPreflight() {
        assertEquals(1, Run.IGNORED.status(), Run.IGNORED::toString);
    }

    @Test
    void javaInputIsNamed() {
        assertTrue(Run.IGNORED.matches("ignored build input .*Local[.]java"), Run.IGNORED::toString);
    }

    @Test
    void runtimeResourceIsNamed() {
        assertTrue(Run.IGNORED.matches("ignored build input .*viewer[.]mjs"), Run.IGNORED::toString);
    }

    @Test
    void reportOnlyCannotExcuseMissingCheckoutInputs() {
        assertEquals(1, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void reportOnlyStillNamesTheIgnoredJavaInput() {
        assertTrue(Run.REPORT_ONLY.matches("ignored build input .*Local[.]java"), Run.REPORT_ONLY::toString);
    }

    @Test
    void trackedIgnoredPatternFilesAndNewOrdinaryFilesPass() {
        assertFalse(Run.TRACKED.matches("ignored build input"), Run.TRACKED::toString);
    }

    // Tracking the script ends the build-input finding, and the frontend inventory then holds it to a gate: a
    // directory named vendor is no evidence that somebody else wrote it.
    @Test
    void aTrackedScriptUnderAVendorDirectoryStillNeedsAGate() {
        assertEquals(1, Run.TRACKED.status(), Run.TRACKED::toString);
    }

    @Test
    void theFrontendInventoryNamesTheVendoredScript() {
        assertTrue(
            Run.TRACKED.matches("vendor/build/viewer[.]mjs lies in no declared node project"), Run.TRACKED::toString
        );
    }

    @Test
    void springBootInheritsTheSamePreflight() {
        assertEquals(1, Run.SPRING.status(), Run.SPRING::toString);
    }

    @Test
    void springBootNamesItsMissingResource() {
        assertTrue(Run.SPRING.matches("ignored build input .*missing[.]mjs"), Run.SPRING::toString);
    }

    /**
     * The builds every test reads, run once and in this order, each on what the one before it left, when the first
     * test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("ignored-build-inputs").write(JAVA_INPUT, LOCAL)
            .write(RESOURCE_INPUT, VIEWER);
        private static final Execution IGNORED = CONSUMER.maven("inputs_ignored", VALIDATE);
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "inputs_report_only", VALIDATE, "-Dairness.enforce=false"
        );
        private static final Execution TRACKED = CONSUMER.git("add", "-f", JAVA_INPUT, RESOURCE_INPUT)
            .write("src/main/resources/new.txt", UNTRACKED).maven("inputs_tracked", VALIDATE);
        private static final Execution SPRING = CONSUMER.edit(
            "pom.xml", pom -> pom.replaceFirst(
                "<artifactId>airness-parent-java</artifactId>", "<artifactId>airness-parent-spring-boot</artifactId>"
            )
        ).write("src/main/resources/vendor/build/missing.mjs", MISSING).maven("inputs_spring", VALIDATE);
    }
}

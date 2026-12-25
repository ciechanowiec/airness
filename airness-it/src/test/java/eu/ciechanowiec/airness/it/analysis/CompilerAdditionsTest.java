package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// What the compiler of a consumer reports beyond the default set of Error Prone, and what it leaves alone: a defect in
// the class file of a dependency, which no change of the project repairs, and the lock an override has to keep.
@Tag("analysis")
@ResourceLock("analysis")
class CompilerAdditionsTest {

    @Test
    void thePlantedDefectsFailTheCompile() {
        assertEquals(1, Run.PLANTED.status(), Run.PLANTED::toString);
    }

    @Test
    void eachAddedCheckNamesItsDefect() {
        assertAll(
            Stream.of(
                "EqualsBrokenForNull", "ComparisonContractViolated", "TimeUnitMismatch", "InsecureCryptoUsage",
                "BanSerializableRead", "TransientMisuse", "UnnecessaryBoxedVariable", "UnnecessaryOptionalGet",
                "RecordComponentAccessorAnnotationConflict", "ConstantPatternCompile"
            ).map(
                check -> () -> assertTrue(Run.PLANTED.matches("Planted[.]java:.*\\[" + check + "\\]"), check)
            )
        );
    }

    @Test
    void aClassShadowingOneOfADependencyIsNamed() {
        assertTrue(Run.PLANTED.matches("Nullable[.]java:.*\\[ClasspathShadowing\\]"), Run.PLANTED::toString);
    }

    @Test
    void aDefectiveClassFileOfADependencyAndAnInheritedLockPassTheCompile() {
        assertEquals(0, Run.ACCEPTED.status(), Run.ACCEPTED::toString);
    }

    @Test
    void anInheritedLockPassesTheRuleAgainstSynchronizedMethods() {
        assertTrue(
            Run.CHECKED.matches("Host:.*ShortMethodName") && !Run.CHECKED.matches("AvoidSynchronizedAtMethodLevel"),
            Run.CHECKED::toString
        );
    }

    /**
     * The builds every test reads, one over the planted defects and two over what has to pass, run once, when the
     * first test reaches them.
     */
    private static final class Run {

        private static final String POM = "pom.xml";
        private static final String MAIN = "src/main/java/";

        // The library declares the annotations its classes carry as provided, so a consumer never receives them.
        private static final String DEPENDENCY = "<dependencies><dependency><groupId>com.dylibso.chicory</groupId>"
            + "<artifactId>wasi</artifactId><version>1.7.5</version></dependency></dependencies></project>";

        private static final Execution PLANTED = Consumer.copy("compiler-additions")
            .copyFrom(fixture("Planted.java"), MAIN + "org/sample/Planted.java")
            .copyFrom(fixture("Nullable.java"), MAIN + "org/jspecify/annotations/Nullable.java")
            .maven("compiler_additions", "compiler:compile");
        // The one-letter method is there for PMD to report, so that a run in which no rule read the class shows.
        private static final Consumer CONSUMER = Consumer.copy("compiler-accepted")
            .edit(POM, pom -> pom.replace("</project>", DEPENDENCY))
            .copyFrom(fixture("Host.java"), MAIN + "org/sample/Host.java");
        private static final Execution ACCEPTED = CONSUMER.maven("compiler_accepted", "compiler:compile");
        private static final Execution CHECKED = CONSUMER.maven("compiler_accepted_checks", "pmd:check");

        private static Path fixture(String name) {
            return Harness.fixture("analysis/additions/" + name);
        }
    }
}

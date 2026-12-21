package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("containers")
@ResourceLock("containers")
class QodanaProfileTest {

    private static final String QODANA = "qodana";

    @Test
    void theIntendedNegativeControlFailsEnforcement() {
        Execution run = QodanaFixtures.profile();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void everyEarlyCounterpartAgreesWithTheRetainedInspectionOnSharedFixtures() {
        Execution check = QodanaFixtures.earlyFindings();
        assertEquals(0, check.status(), check::toString);
    }

    @Test
    void innerclassoninterfaceReportsNothingOnTheFixture() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("\"ruleId\": \"InnerClassOnInterface\""), run::toString);
    }

    @Test
    void classwithtoomanydependenciesReportsNothingOnTheFixture() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("\"ruleId\": \"ClassWithTooManyDependencies\""), run::toString);
    }

    @Test
    void singletonReportsNothingOnTheFixture() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("\"ruleId\": \"Singleton\""), run::toString);
    }

    @Test
    void magicnumberReportsNothingOnTheFixture() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("\"ruleId\": \"MagicNumber\""), run::toString);
    }

    @Test
    void switchstatementReportsNothingOnTheFixture() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("\"ruleId\": \"SwitchStatement\""), run::toString);
    }

    @Test
    void aSwitchWithoutADefaultIsStillReported() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.reported("\"ruleId\": \"SwitchStatementsWithoutDefault\""), run::toString);
    }

    @Test
    void theSwitchWithoutADefaultIsPlacedAtItsStatement() {
        Execution run = QodanaFixtures.profile();
        assertTrue(
            run.findings().has(
                QODANA, "src/main/java/org/sample/IncompleteDispatch.java:26", "^SwitchStatementsWithoutDefault "
            ),
            run.findings()::toString
        );
    }

    @Test
    void theOverCoupledClassIsPlacedAtItsDeclaration() {
        Execution run = QodanaFixtures.profile();
        assertTrue(
            run.findings().has(
                QODANA, "src/main/java/org/sample/CommandRouter.java:9", "^ClassCoupling .*overly coupled"
            ),
            run.findings()::toString
        );
    }
}

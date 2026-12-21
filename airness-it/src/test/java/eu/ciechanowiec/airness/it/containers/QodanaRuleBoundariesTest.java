package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("containers")
@ResourceLock("containers")
class QodanaRuleBoundariesTest {

    @Test
    void classcouplingStillReportsAnOverCoupledClass() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.reported("'CommandRouter' is overly coupled"), run::toString);
    }

    @Test
    void classcouplingLeavesCommandRunnerAlone() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("'CommandRunner' is overly coupled"), run::toString);
    }

    @Test
    void classcouplingLeavesJdkHeavyAlone() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("'JdkHeavy' is overly coupled"), run::toString);
    }

    @Test
    void fieldcountStillReportsAClassCarryingTooMuchStateOfItsOwn() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.reported("'Consignment' has too many fields"), run::toString);
    }

    @Test
    void fieldcountLeavesTheBoundsAndTablesAClassHoldsAsConstantsAlone() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("'Soundings' has too many fields"), run::toString);
    }

    @Test
    void aStaticOnlyClassWithAMainIsStillReported() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.reported("Class 'Tool' has only 'static' members"), run::toString);
    }

    @Test
    void questionablenameLeavesTheDomainWordBarAlone() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("Questionable name 'bar'"), run::toString);
    }

    @Test
    void questionablenameLeavesTheDomainWordThenAlone() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.unreported("Questionable name 'then'"), run::toString);
    }

    @Test
    void exceptionpackageStillReportsAProductionPackageOfExceptionsAlone() {
        Execution run = QodanaFixtures.profile();
        assertTrue(
            QodanaFixtures.reported("Package 'org.sample.failure' contains only exception classes"), run::toString
        );
    }

    @Test
    void exceptionpackageLeavesATestPackageHoldingOnlyTestsAlone() {
        Execution run = QodanaFixtures.profile();
        assertTrue(
            QodanaFixtures.unreported("Package 'org.sample.probe' contains only exception classes"), run::toString
        );
    }

    @Test
    void questionablenameStillReportsAPlaceholder() {
        Execution run = QodanaFixtures.profile();
        assertTrue(QodanaFixtures.reported("Questionable name 'foo'"), run::toString);
    }
}

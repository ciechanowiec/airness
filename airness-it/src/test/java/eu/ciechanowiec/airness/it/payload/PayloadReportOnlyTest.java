package eu.ciechanowiec.airness.it.payload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.ResourceLock;

// The Payload application with one defect planted per Payload gate reports each one in a single report-only build,
// with the Payload layer's ESLint rules among them.
@Tag("payload")
@ResourceLock("payload")
@Timeout(value = PayloadFixtures.SETUP_MINUTES, unit = TimeUnit.MINUTES)
class PayloadReportOnlyTest {

    @Test
    void reportOnlyModePrintsEveryPlantedFinding() {
        Execution run = PayloadFixtures.report();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void preflightReportsATypePackageAtAnotherVersionThanTheLayerPins() {
        Execution run = PayloadFixtures.report();
        assertTrue(
            run.matches("@types/react resolves to 19[.]2[.]2, but the Payload layer runs 19[.]3[.]3"), run::toString
        );
    }

    @Test
    void payloadBlocklistReportsADriverPayloadHasNoAdapterFor() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("tedious is refused by the Payload layer"), run::toString);
    }

    @Test
    void payloadSourceRulesReportsAnUnboundedRead() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("src/lib/reads[.]ts:4 \\[no-unbounded-find\\]"), run::toString);
    }

    @Test
    void payloadSourceRulesRefusesAnAuthCollectionThatKeepsNativeLogin() {
        Execution run = PayloadFixtures.report();
        assertTrue(
            run.matches("src/collections/Members[.]ts:[0-9]+ \\[forbid-local-strategy\\] native login is banned"),
            run::toString
        );
    }

    @Test
    void payloadSourceRulesReportsAHandlerServedFromOutsideSourceEndpoints() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("src/collections/Posts[.]ts:[0-9]+ \\[require-endpoint-module\\]"), run::toString);
    }

    @Test
    void adminViewsReportsACustomViewNoSpecificationScans() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("src/payload[.]config[.]ts:[0-9]+ \\[admin-view-un(driven|scanned)\\]"), run::toString);
    }

    @Test
    void payloadEnvironmentReportsAnUndocumentedVariable() {
        Execution run = PayloadFixtures.report();
        assertTrue(
            run.matches("UNDOCUMENTED_URL: read by src/lib/environment[.]ts but documented in no example file"),
            run::toString
        );
    }

    @Test
    void payloadGeneratedReportsTheHandEditedTypes() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("src/payload-types[.]ts changed when regenerated"), run::toString);
    }

    @Test
    void payloadGeneratedReportsTheHandEditedImportMap() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("src/app/[(]payload[)]/admin/importMap[.]js changed when regenerated"), run::toString);
    }

    @Test
    void wiringHoldsTheResolvedPackageToTheAirnessParentPayloadVersion() {
        Execution run = PayloadFixtures.report();
        assertTrue(
            run.matches(
                "resolves @airness/payload " + PayloadFixtures.MISMATCHED_VERSION
                    + ", but the module's Airness parent names " + Harness.version()
            ),
            run::toString
        );
    }

    @Test
    void payloadDefaultsReportsTheFolderCollectionPayloadBuildsWithItsDefaultAccess() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("payload-folders"), run::toString);
    }

    @Test
    void payloadDefaultsReportsAnUploadCollectionThatStoresAPictureAsItArrived() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("upload collection \"posts\" stores an uploaded picture as it arrived"), run::toString);
    }

    @Test
    void payloadMigrationsReportsASchemaChangeNoMigrationRecords() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("ALTER TABLE \"posts\" ADD COLUMN \"folder_id\""), run::toString);
    }

    @Test
    void eslintAppliesThePayloadLayerRulesToAnInlineFunctionInACollection() {
        Execution run = PayloadFixtures.report();
        assertTrue(
            run.matches("error  No inline functions in collection, global, field or block configs"), run::toString
        );
    }

    @Test
    void eslintRefusesPayloadDestructuredOutOfRequestInAHook() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("error  Do not destructure payload out of the request"), run::toString);
    }

    @Test
    void eslintRefusesAHookReadingTheRequestBody() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("error  Read req.data only in an endpoint handler"), run::toString);
    }
}

package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.governance.software.SoftwareProject;
import eu.ciechanowiec.airness.maven.CompletionSession;
import eu.ciechanowiec.airness.maven.NpmFixture;
import eu.ciechanowiec.airness.maven.npm.NpmReportInputs;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.SessionData;
import org.junit.jupiter.api.Test;

class ReportAggregationTest {

    private static final int SHA256_LENGTH = 64;
    private static final String FIRST = "first";
    private static final String COMPILE = "compile";
    private static final String MIT = "MIT";

    @Test
    void rejectsConflictingNoticeBytesForTheSamePublishedArtifact() {
        ReportModule first = module(FIRST, COMPILE, MIT);
        ReportPackage original = first.packages().getFirst();
        ReportPackage changed = new ReportPackage(
            original.coordinate(), original.licenses(), original.uses(),
            Map.of("LICENSE", "different bytes")
        );
        ReportModule second = new ReportModule("sample:second:jar:1", List.of(changed), List.of(), Map.of());
        assertThrows(IllegalStateException.class, () -> ReportAggregation.packages(List.of(first, second)));
    }

    @Test
    void mergesSharedCoordinatesWithoutLosingModuleScopes() {
        ReportModule first = module(FIRST, COMPILE, MIT);
        ReportModule second = module("second", "test", MIT);
        List<ReportPackage> packages = ReportAggregation.packages(List.of(first, second));
        assertEquals(1, packages.size());
        assertEquals(List.of(COMPILE, "test"), packages.getFirst().uses().stream().map(ReportUse::scope).toList());
        assertTrue(packages.getFirst().production());
    }

    @Test
    void refusesConflictingSupplierDeclarationsForTheSameCoordinate() {
        assertThrows(
            IllegalStateException.class,
            () -> ReportAggregation.packages(
                List.of(module(FIRST, COMPILE, MIT), module("second", "test", "BSD"))
            )
        );
    }

    @Test
    void closesOnlyWhenEveryAwaitedModuleCompletesAndOnlyOncePerSession() {
        SessionData data = new DefaultSessionData();
        List<String> awaited = List.of("sample:first:jar:1", "sample:second:jar:1");
        assertFalse(CompletionSession.complete(data, "sample:first:jar:1", awaited));
        assertTrue(CompletionSession.complete(data, "sample:second:jar:1", awaited));
        assertFalse(CompletionSession.complete(data, "sample:second:jar:1", awaited));
        assertThrows(IllegalStateException.class, () -> ReportSession.source(data));
    }

    @Test
    void keepsTheRecordOfAStepThatWaitsForEveryModuleApartFromCompletion() {
        SessionData data = new DefaultSessionData();
        String step = "structure";
        String last = "sample:last:jar:1";
        List<String> awaited = List.of("sample:early:jar:1", last);
        assertFalse(CompletionSession.complete(data, step, awaited.getFirst(), awaited));
        assertFalse(CompletionSession.complete(data, last, awaited), "completion keeps its own record");
        assertTrue(CompletionSession.complete(data, step, last, awaited));
        assertFalse(CompletionSession.complete(data, step, last, awaited));
    }

    @Test
    void embedsAllResolvedVersionsAndSupplierLicenseNamesInTheAggregateSbom() {
        List<ReportModule> modules = List.of(module(FIRST, COMPILE, "MIT License"));
        String sbom = ReportSbom.assemble(ReportAggregation.packages(modules), modules);
        assertTrue(sbom.contains("\"bomFormat\":\"CycloneDX\""));
        assertTrue(sbom.contains("\"name\":\"MIT License\""));
        assertTrue(sbom.contains("example:library:jar:1.0"));
    }

    @Test
    void mergesTheNpmDocumentsAndTheToolchainIntoTheOneSbom() {
        ReportModule web = webModule();
        List<ReportModule> modules = List.of(module(FIRST, COMPILE, MIT), web);
        String sbom = ReportSbom.assemble(ReportAggregation.packages(modules), modules);
        assertTrue(sbom.contains("\"purl\":\"pkg:npm/%40scope/kit@2.0.0\""), "the npm document's packages");
        assertTrue(sbom.contains("\"bom-ref\":\"pkg:npm/web@1.0.0\""), "the node project itself");
        assertTrue(sbom.contains("\"content\":\"" + "b".repeat(SHA256_LENGTH) + "\""), "the pinned Node and its hash");
        assertTrue(sbom.contains("example:library:jar:1.0"), "beside the Maven artifacts");
        assertEquals(1, sbom.split("\"bom-ref\":\"pkg:npm/left-pad@1.3.0\"", -1).length - 1, "listed once");
        assertTrue(sbom.contains("\"ref\":\"sample:web:pom:1\""), "one graph joins the module to its node project");
    }

    @Test
    void namesEachMavenComponentByItsPackageUrlAndTheProductTheDocumentDescribes() {
        ReportPackage classified = new ReportPackage(
            "example:native:jar:linux-x86_64:1.0+2", List.of(), List.of(new ReportUse(FIRST, COMPILE, "Direct")),
            Map.of()
        );
        List<ReportModule> modules = List.of(
            module(FIRST, COMPILE, MIT),
            new ReportModule("sample:second:jar:1", List.of(classified), List.of(), Map.of())
        );
        JsonNode sbom = ReportJson.parse(
            DescribedSbom.of(
                ReportSbom.assemble(ReportAggregation.packages(modules), modules),
                new SoftwareProject("Shop", "A shop", "3.1", "Owner", "owner@example.org"), "2027-01-02T03:04:05Z"
            )
        );
        assertEquals(
            Set.of(
                "pkg:maven/example/library@1.0?type=jar",
                "pkg:maven/example/native@1.0%2B2?classifier=linux-x86_64&type=jar",
                "pkg:maven/sample/first@1?type=jar", "pkg:maven/sample/second@1?type=jar"
            ),
            sbom.path("components").valueStream().map(component -> component.path("purl").asText())
                .collect(Collectors.toSet())
        );
        JsonNode metadata = sbom.path("metadata");
        assertEquals("2027-01-02T03:04:05Z", metadata.path("timestamp").asText());
        assertEquals("airness-maven-plugin", metadata.at("/tools/components/0/name").asText());
        assertEquals(
            "Shop 3.1", metadata.at("/component/name").asText() + ' ' + metadata.at("/component/version").asText()
        );
    }

    @Test
    void listsAPackageOneNodeProjectInstallsAsInstalledWithItsLicense() {
        String absent = platformDocument("[]", "optional", "false");
        String present = platformDocument("[{\"expression\": \"MIT\"}]", "required", "true");
        for (List<String> documents : List.of(List.of(absent, present), List.of(present, absent))) {
            JsonNode component = onlyComponent(documents);
            assertEquals(
                "[{\"name\":\"airness:installed\",\"value\":\"true\"}]", component.path("properties").toString()
            );
            assertEquals(MIT, component.at("/licenses/0/expression").asText());
            assertEquals("required", component.path("scope").asText());
        }
    }

    private static JsonNode onlyComponent(List<String> documents) {
        ReportModule module = new ReportModule(
            "sample:web:pom:1", List.of(), List.of(), Map.of(NpmReportInputs.DOCUMENTS, documents.toString())
        );
        return ReportJson.parse(ReportSbom.assemble(List.of(), List.of(module))).path("components").path(0);
    }

    private static String platformDocument(String licenses, String scope, String installed) {
        return """
            {"components": [{"type": "library", "bom-ref": "pkg:npm/%%40esbuild/linux-x64@1.0.0", "name": "linux-x64",
              "version": "1.0.0", "licenses": %s, "scope": "%s",
              "properties": [{"name": "airness:installed", "value": "%s"}]}]}
            """.formatted(licenses, scope, installed);
    }

    private static ReportModule webModule() {
        ReportPackage npm = new ReportPackage(
            "pkg:npm/left-pad@1.3.0", List.of("SSPL-1.0"), List.of(new ReportUse("web", "npm", "direct")), Map.of()
        );
        ReportPackage node = new ReportPackage(
            "pkg:generic/node@26.11.1?checksum=sha256:" + "b".repeat(SHA256_LENGTH), List.of(MIT),
            List.of(new ReportUse("web", "build", "direct")), Map.of()
        );
        return new ReportModule(
            "sample:web:pom:1", List.of(npm, node), List.of(), Map.of(
                "Graph", "{\"sample:web:pom:1\": [\"pkg:npm/web@1.0.0\"]}",
                NpmReportInputs.DOCUMENTS, "[" + NpmFixture.SBOM + "]"
            )
        );
    }

    private static ReportModule module(String name, String scope, String license) {
        ReportPackage entry = new ReportPackage(
            "example:library:jar:1.0", List.of(license),
            List.of(new ReportUse(name, scope, "Direct")), Map.of("LICENSE", "Published license")
        );
        return new ReportModule("sample:" + name + ":jar:1", List.of(entry), List.of(), Map.of());
    }
}

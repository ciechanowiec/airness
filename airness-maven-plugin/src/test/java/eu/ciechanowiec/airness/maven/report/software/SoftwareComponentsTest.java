package eu.ciechanowiec.airness.maven.report.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.ReportImagePackage;
import eu.ciechanowiec.airness.governance.report.ReportInventory;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.governance.software.ComponentGroup;
import eu.ciechanowiec.airness.governance.software.SoftwareComponent;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SoftwareComponentsTest {

    private static final String MIT = "MIT";
    private static final String MODULE = "org.sample:shop:jar:1.0";
    private static final String KIT = "pkg:npm/%40scope/kit@2.0.0";
    private static final String PARSER = "org.lib:parser:jar:3.1";
    private static final String SCANNER = "pkg:docker/org/scanner@v1?checksum=sha256:0a&repository_url=ghcr.io";
    private static final ReportInventory INVENTORY = new ReportInventory(
        List.of(
            used(
                KIT, "MIT License", new ReportUse(MODULE, "development", "Direct"), new ReportUse(
                    MODULE, "production", "Transitive"
                )
            ),
            used(PARSER, "", new ReportUse(MODULE, "test", "Direct")), used(SCANNER, MIT, ReportUse.tool(MODULE))
        ), List.of(), new ReportLicensePolicy(Set.of(MIT), Map.of("MIT License", MIT)),
        List.of(new ReportImagePackage("pkg:apk/alpine/zlib@1.3?distro=3", List.of("Zlib", MIT)))
    );
    private static final OwnParts OWN = new OwnParts(
        Set.of("org.sample:shop", "org.other:sibling"), Set.of("@shop/ui", "@scope/kit")
    );
    private static final String LISTED = """
        {"bom-ref": "%s", "properties": [{"name": "airness:image", "value": "web/Dockerfile"},
         {"name": "airness:carried", "value": "next/dist"}]},
        {"bom-ref": "%s"}, {"bom-ref": "%s", "type": "container"},
        {"bom-ref": "pkg:apk/alpine/zlib@1.3?distro=3", "type": "library",
         "properties": [{"name": "airness:image", "value": "web/Dockerfile"}]},
        {"bom-ref": "pkg:npm/other-system@1.0.0", "properties": [{"name": "airness:installed", "value": "false"}]},
        {"bom-ref": "%s", "type": "library"}, {"bom-ref": "pkg:npm/shop-web", "type": "application",
         "properties": [{"name": "airness:image", "value": "web/Dockerfile"}]},
        {"bom-ref": "os:alpine@3", "type": "operating-system"},
        {"bom-ref": "org.sample:shop:jar:1.0 image web/Dockerfile", "type": "container"}
        """.formatted(KIT, PARSER, SCANNER, MODULE);

    @Test
    void listsWhatTheSbomListsApartFromTheProjectItself() {
        List<SoftwareComponent> components = read(LISTED);
        assertEquals(
            List.of(
                "@scope/kit 2.0.0", "alpine/zlib 1.3", "ghcr.io/org/scanner v1", "org.lib:parser 3.1",
                "other-system 1.0.0"
            ),
            components.stream().map(component -> component.name() + ' ' + component.version()).toList()
        );
        assertEquals(
            List.of(
                ComponentGroup.INCLUDED, ComponentGroup.IMAGE, ComponentGroup.DEVELOPMENT, ComponentGroup.DEVELOPMENT,
                ComponentGroup.ABSENT
            ), components.stream().map(SoftwareComponent::group).toList()
        );
    }

    @Test
    void namesADeclaredFileByItsOwnName() {
        String font = "file:src/main/resources/fonts/Serif.ttf";
        ReportInventory inventory = new ReportInventory(
            List.of(used(font, MIT, new ReportUse(MODULE, ReportUse.PRODUCTION, ReportUse.BUNDLED))), List.of(),
            INVENTORY.policy()
        );
        SoftwareComponent found = SoftwareComponents.of(inventory, OWN).read(
            ReportJson.parse("{\"components\": [{\"bom-ref\": \"" + font + "\", \"type\": \"file\"}]}")
        ).getFirst();
        assertEquals("Serif.ttf", found.name());
        assertEquals("", found.version());
        assertEquals(ComponentGroup.INCLUDED, found.group());
        assertTrue(found.bundled());
    }

    @Test
    void readsLicensesUsesAndPlaces() {
        List<SoftwareComponent> components = read(LISTED);
        SoftwareComponent kit = components.getFirst();
        assertEquals(MIT, kit.license(), "the policy names the license");
        assertTrue(kit.bundled());
        assertEquals(List.of("web/Dockerfile"), kit.images());
        assertFalse(kit.direct(), "only its production use counts");
        assertEquals("Zlib OR MIT", components.get(1).license());
        assertEquals("", components.get(3).license(), "an undeclared license is no license");
    }

    @Test
    void leavesOutWhatTheProjectItselfConsistsOf() {
        List<String> names = read(
            LISTED + """
                , {"bom-ref": "org.other:sibling:jar:1.0", "type": "library"},
                {"bom-ref": "pkg:npm/%40shop/ui@1.0.0", "type": "library",
                 "properties": [{"name": "airness:image", "value": "web/Dockerfile"}]}
                """
        ).stream().map(SoftwareComponent::name).toList();
        assertFalse(names.contains("org.other:sibling"), "a module this build left out is still the project");
        assertFalse(names.contains("@shop/ui"), "a workspace member in an image is the project");
        assertTrue(names.contains("@scope/kit"), "a registry package keeps its place, whatever a member is called");
    }

    @Test
    void groupsWhatAnImageHoldsWithTheImage() {
        String image = "\"properties\": [{\"name\": \"airness:image\", \"value\": \"web/Dockerfile\"}";
        List<SoftwareComponent> components = read(
            LISTED.replace("{\"bom-ref\": \"" + PARSER + "\"}", "{\"bom-ref\": \"" + PARSER + "\", " + image + "]}")
                .replace(
                    "\"properties\": [{\"name\": \"airness:installed\"", image + ", {\"name\": \"airness:installed\""
                )
        );
        assertEquals(
            ComponentGroup.IMAGE, named(components, "org.lib:parser").group(), "a tool that ships is no mere tool"
        );
        assertEquals(
            ComponentGroup.IMAGE, named(components, "other-system").group(), "not installed here, but shipped"
        );
    }

    @Test
    void tellsTheArchivesOfOneReleaseApart() {
        ReportInventory inventory = new ReportInventory(
            List.of(
                used("org.lib:jffi:jar:1.3", MIT, new ReportUse(MODULE, "compile", "Direct")),
                used("org.lib:jffi:jar:native:1.3", MIT, new ReportUse(MODULE, "production", ReportUse.BUNDLED))
            ), List.of(), INVENTORY.policy()
        );
        List<SoftwareComponent> components = SoftwareComponents.of(inventory, OWN).read(
            ReportJson.parse(
                "{\"components\": [{\"bom-ref\": \"org.lib:jffi:jar:1.3\"},"
                    + "{\"bom-ref\": \"org.lib:jffi:jar:native:1.3\"}]}"
            )
        );
        assertEquals(
            List.of("org.lib:jffi", "org.lib:jffi:native"), components.stream().map(SoftwareComponent::name).toList()
        );
        assertEquals(List.of(false, true), components.stream().map(SoftwareComponent::bundled).toList());
    }

    private static SoftwareComponent named(List<SoftwareComponent> components, String name) {
        return components.stream().filter(component -> name.equals(component.name())).findFirst().orElseThrow();
    }

    @Test
    void refusesAnSbomThatDisagreesWithTheReport() {
        IllegalStateException omitted = assertThrows(
            IllegalStateException.class, () -> read("{\"bom-ref\": \"" + KIT + "\"}")
        );
        assertTrue(String.valueOf(omitted.getMessage()).contains(PARSER), omitted::getMessage);
        IllegalStateException unknown = assertThrows(
            IllegalStateException.class, () -> read(
                LISTED + ", {\"bom-ref\": \"pkg:npm/stranger@1.0.0\", \"type\": \"library\"}"
            )
        );
        assertTrue(String.valueOf(unknown.getMessage()).contains("stranger"), unknown::getMessage);
    }

    private static List<SoftwareComponent> read(String components) {
        return SoftwareComponents.of(INVENTORY, OWN)
            .read(ReportJson.parse("{\"components\": [" + components + "]}"));
    }

    private static ReportPackage used(String coordinate, String license, ReportUse... uses) {
        return new ReportPackage(
            coordinate, license.isEmpty() ? List.of() : List.of(license), List.of(uses), Map.of()
        );
    }
}

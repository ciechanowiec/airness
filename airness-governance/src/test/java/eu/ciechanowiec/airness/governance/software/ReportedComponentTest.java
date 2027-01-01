package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReportedComponentTest {

    @Test
    void linksToThePageOfThePublicRegistry() {
        assertEquals("https://www.npmjs.com/package/@scope/kit/v/1.0%2B2", page("@scope/kit", "1.0+2", "npm", false));
        assertEquals("https://rubygems.org/gems/rouge/versions/4.0", page("rouge", "4.0", "gem", false));
        assertEquals(
            "https://central.sonatype.com/artifact/org.sample/parser/2.0", page(
                "org.sample:parser", "2.0", "maven", false
            )
        );
        assertEquals(
            page("org.sample:parser", "2.0", "maven", false), page("org.sample:parser:data", "2.0", "maven", false),
            "every archive of a release has the page of the release"
        );
    }

    @Test
    void linksNowhereWithoutAPublishedRelease() {
        assertEquals("", page("kit", "", "npm", false), "no version, no page");
        assertEquals("", page("kit", "1.0", "npm", true), "a bundled copy can differ from the release");
        assertEquals("", page("busybox", "1.38", "apk", false), "no registry anybody can open");
    }

    @Test
    void namesWhatTheListDoesNotHoldWithoutAPlaceInIt() {
        ReportedComponent file = ReportedComponent.unlisted("bundle.js", Optional.empty());
        assertFalse(file.listed());
        assertEquals("bundle.js", file.name());
        assertEquals("", file.group());
        assertTrue(new ReportedComponent(1, file.component(), List.of(), false, Optional.empty()).listed());
    }

    private static String page(String name, String version, String kind, boolean bundled) {
        return new ReportedComponent(
            1, new SoftwareComponent(
                new SoftwareComponent.Identity(name, name, version, kind), ComponentGroup.INCLUDED, "MIT",
                LicenseClass.PERMISSIVE, true, bundled, List.of()
            ), List.of(), false, Optional.empty()
        ).page();
    }
}

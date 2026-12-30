package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Every form a component's identity takes is read into its kind, short name and version, and the full identity is
 * kept beside them.
 */
class ComponentIdentityTest {

    @Test
    void readsAMavenCoordinateWithAndWithoutAClassifier() {
        ComponentIdentity plain = ComponentIdentity.of("com.example:library:jar:1.2.3");
        ComponentIdentity classified = ComponentIdentity.of("com.github.jnr:jffi:jar:native:1.3.13");
        assertAll(
            () -> assertEquals(
                new ComponentIdentity(
                    ComponentKind.MAVEN, "com.example:library", "1.2.3", "com.example:library:jar:1.2.3"
                ),
                plain
            ),
            () -> assertEquals("com.github.jnr:jffi:native", classified.display()),
            () -> assertEquals("1.3.13", classified.version()),
            () -> assertEquals("com.github.jnr:jffi:native 1.3.13", classified.title()),
            () -> assertTrue(classified.abbreviated(), "the title leaves out the type, which the section states")
        );
    }

    @Test
    void readsAnNpmPackageUrlScopedOrNotWithItsQualifiersLeftOut() {
        assertAll(
            () -> assertEquals(
                new ComponentIdentity(
                    ComponentKind.NPM, "@img/sharp-libvips-linuxmusl-x64", "1.3.3",
                    "pkg:npm/%40img/sharp-libvips-linuxmusl-x64@1.3.3"
                ),
                ComponentIdentity.of("pkg:npm/%40img/sharp-libvips-linuxmusl-x64@1.3.3")
            ),
            () -> assertEquals("left-pad 1.0.0", ComponentIdentity.of("pkg:npm/left-pad@1.0.0?arch=x64").title()),
            () -> assertEquals("unversioned", ComponentIdentity.of("pkg:npm/unversioned").title()),
            () -> assertEquals(ComponentIdentity.NO_VERSION, ComponentIdentity.of("pkg:npm/trailing@").version())
        );
    }

    @Test
    void readsAGemDeclarationWhoseNameHoldsHyphensAndWhoseVersionNamesAPlatform() {
        assertAll(
            () -> assertEquals(
                new ComponentIdentity(
                    ComponentKind.GEM, "ffi-bindings-libfixposix", "0.5.1",
                    "ffi-bindings-libfixposix-0.5.1.gem"
                ),
                ComponentIdentity.of("ffi-bindings-libfixposix-0.5.1.gem")
            ),
            () -> assertEquals("thread_safe 0.3.6-java", ComponentIdentity.of("thread_safe-0.3.6-java.gem").title()),
            () -> assertEquals(ComponentKind.OTHER, ComponentIdentity.of("unversioned.gem").kind())
        );
    }

    @Test
    void namesACarriedPackageWithoutAVersionAndAPartOfAPackage() {
        ComponentIdentity carried = ComponentIdentity.of("pkg:npm/busboy?carried_by=next%4016.5.3&path=dist/busboy");
        ComponentIdentity part = ComponentIdentity.of("pkg:npm/next@16.5.3#dist/%40vercel/og/satori");
        assertAll(
            () -> assertEquals("busboy", carried.title()),
            () -> assertTrue(carried.abbreviated(), "its section says which package carries it"),
            () -> assertEquals("next/dist/@vercel/og/satori 16.5.3", part.title()),
            () -> assertEquals(ComponentKind.NPM, part.kind())
        );
    }

    @Test
    void namesAnyOtherFileByItsFileNameAndKeepsItsPathOrAddress() {
        ComponentIdentity path = ComponentIdentity.of("src/main/resources/fonts/Serif-Regular.ttf");
        ComponentIdentity address = ComponentIdentity.of("https://example.com/models/v1/detector.onnx");
        ComponentIdentity declared = ComponentIdentity.of("prawn-2.4.0-adobe-font-metrics");
        assertAll(
            () -> assertEquals(List.of(ComponentKind.OTHER, ComponentKind.OTHER), List.of(path.kind(), address.kind())),
            () -> assertEquals("Serif-Regular.ttf", path.title()),
            () -> assertEquals("detector.onnx", address.display()),
            () -> assertTrue(address.abbreviated()),
            () -> assertEquals("prawn-2.4.0-adobe-font-metrics", declared.title()),
            () -> assertFalse(declared.abbreviated(), "a name shown whole needs no repetition"),
            () -> assertEquals("https://example.com/", ComponentIdentity.of("https://example.com/").display()),
            () -> assertEquals(ComponentKind.OTHER, ComponentIdentity.of("group:artifact:jar::1").kind()),
            () -> assertEquals(ComponentKind.OTHER, ComponentIdentity.of("a:b:c").kind())
        );
    }

    @Test
    void ordersByKindThenByNameRegardlessOfCase() {
        List<String> names = List.of(
            "pkg:npm/zod@3.0.0", "fonts/Zilla.ttf", "Ascii85-2.0.1.gem", "afm-0.2.2.gem", "org.b:beta:jar:1",
            "org.a:Alpha:jar:1", "org.a:alpha:jar:1"
        );
        assertEquals(
            List.of(
                "org.a:Alpha:jar:1", "org.a:alpha:jar:1", "org.b:beta:jar:1", "afm-0.2.2.gem", "Ascii85-2.0.1.gem",
                "pkg:npm/zod@3.0.0", "fonts/Zilla.ttf"
            ),
            names.stream().map(ComponentIdentity::of).sorted(ComponentIdentity.ORDER).map(ComponentIdentity::name)
                .toList()
        );
    }
}

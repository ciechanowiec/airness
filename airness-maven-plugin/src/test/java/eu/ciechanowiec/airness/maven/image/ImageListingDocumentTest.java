package eu.ciechanowiec.airness.maven.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.report.evidence.ImageDocuments;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The scanner's document is completed with the runtimes it leaves out, each at the version the runtime itself states,
 * and with the license expressions it splits.
 */
class ImageListingDocumentTest {

    private static final String NODE = "/usr/local/bin/node";
    private static final String JAVA = "/opt/java/openjdk/bin/java";
    private static final String TEMURIN = """
        openjdk 25.0.5.1 2026-11-17 LTS
        OpenJDK Runtime Environment Temurin-25.0.5.1+2 (build 25.0.5.1+2-LTS)
        OpenJDK 64-Bit Server VM Temurin-25.0.5.1+2 (build 25.0.5.1+2-LTS, mixed mode, sharing)
        """;

    @Test
    void addsEachRuntimeOnceAtTheVersionItStates() {
        String copy = "/app/node";
        String contents = "runtime\tnode\t" + NODE + "\nruntime\tnode\t" + copy + "\nruntime\tjava\t" + JAVA + '\n';
        JsonNode document = new ImageListing(
            ImageDocuments.document("alpine", "3.24.1", ImageDocuments.npm("glob", "13.0.6")), contents,
            Map.of(NODE, "v26.15.1\n", copy, "v26.15.1\n", JAVA, TEMURIN)
        ).document();
        assertAll(
            () -> assertEquals(List.of(NODE, copy, JAVA), ImageListing.runtimes(contents)),
            () -> assertEquals(
                List.of("", "pkg:npm/glob@13.0.6", "pkg:generic/node@26.15.1", "pkg:generic/openjdk@25.0.5.1%2B2"),
                document.path("components").valueStream().map(component -> component.path("purl").asText()).toList()
            ),
            () -> assertEquals("25.0.5.1+2", document.path("components").path(3).path("version").asText())
        );
    }

    @Test
    void readsTheBuildOfEveryVendorAndRelease() {
        Map<String, String> printed = Map.of(
            "(build 25.0.1+9-LTS)", "25.0.1%2B9", "(build 25+36-LTS)", "25%2B36",
            "(build 25.0.1+8-LTS-jvmci-b01)", "25.0.1%2B8", "(build 25.0.1+8-Debian-1)", "25.0.1%2B8"
        );
        assertAll(
            printed.entrySet().stream().map(
                entry -> () -> assertEquals(
                    "pkg:generic/openjdk@" + entry.getValue(),
                    java("openjdk 25\nOpenJDK Runtime Environment " + entry.getKey()).document().path("components")
                        .path(1).path("purl").asText()
                )
            )
        );
    }

    @Test
    void refusesARuntimeThatStatesNoVersion() {
        IllegalStateException refusal = assertThrows(
            IllegalStateException.class, () -> java("Unrecognized option: --version").document()
        );
        assertTrue(
            String.valueOf(refusal.getMessage()).startsWith("The image holds " + JAVA + ", which states no version"),
            refusal.getMessage()
        );
    }

    @Test
    void refusesARuntimeLineItCannotRead() {
        assertThrows(IllegalStateException.class, () -> ImageListing.runtimes("runtime\tnode\t/a\tb/node\n"));
    }

    @Test
    void restoresTheExpressionAnAlpinePackageDeclares() {
        String contents = """
            declares\tlibgcc\t15.2.0-r9\tGPL-2.0-or-later AND LGPL-2.1-or-later
            declares\tfreetype\t2.14.1-r0\tFTL OR GPL-2.0-or-later
            declares\tzlib\t1.3.2-r0\tZlib
            declares\tlegacy\t1.0-r0\tMIT BSD
            declares\tglob\t13.0.6\tMIT AND ISC
            """;
        JsonNode components = new ImageListing(
            ImageDocuments.document(
                "alpine", "3.24.1", ImageDocuments.apk("libgcc", "gcc", "15.2.0-r9"),
                ImageDocuments.apk("freetype", "freetype", "2.14.1-r0"), ImageDocuments.apk("zlib", "zlib", "1.3.2-r0"),
                ImageDocuments.apk("legacy", "legacy", "1.0-r0"), ImageDocuments.npm("glob", "13.0.6")
            ), contents, Map.of()
        ).document().path("components");
        String listed = "[{\"license\":{\"id\":\"Zlib\"}}]";
        assertEquals(
            List.of(
                "[{\"expression\":\"GPL-2.0-or-later AND LGPL-2.1-or-later\"}]",
                "[{\"expression\":\"FTL OR GPL-2.0-or-later\"}]", listed, listed, "[{\"license\":{\"name\":\"MIT\"}}]"
            ),
            components.valueStream().skip(1).map(component -> component.path("licenses").toString()).toList(),
            "a single license, a text that is no expression and a package of another manager stay as the scanner listed"
        );
    }

    private static ImageListing java(String printed) {
        return new ImageListing(
            ImageDocuments.document("alpine", "3.24.1"), "runtime\tjava\t" + JAVA + '\n', Map.of(JAVA, printed)
        );
    }
}

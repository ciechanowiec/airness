package eu.ciechanowiec.airness.governance.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An entry that excuses a system package of a container image says when it ends, and no other entry has to.
 */
class SuppressionEndTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);

    @TempDir
    private Path directory;

    @Test
    void endsEveryEntryForASystemPackageOfAnImage() {
        String entry = """
            <suppressions>
                <suppressionGroup%s>
                    <suppress%s>
                        <notes>Nothing calls it. Added 2026-11-15. Mitigation: The base moves.</notes>
                        <packageUrl>%s</packageUrl>
                        <cve>CVE-2026-7000</cve>
                    </suppress>
                </suppressionGroup>
            </suppressions>
            """;
        String until = " until=\"2026-12-15Z\"";
        List.of("pkg:apk/alpine/zlib@1.3.2-r0", "pkg:deb/debian/zlib1g@1.3", "pkg:rpm/fedora/zlib@1.3").forEach(
            purl -> assertAll(
                () -> assertTrue(
                    this.problems(entry.formatted("", "", purl)).getFirst().contains("say when it ends"), purl
                ),
                () -> assertEquals(List.of(), this.problems(entry.formatted("", until, purl))),
                () -> assertEquals(List.of(), this.problems(entry.formatted(until, "", purl))),
                () -> assertEquals(
                    List.of(), this.problems(entry.formatted("", " until=\"2027-02-13\"", purl)),
                    "the ninetieth day is still allowed"
                ),
                () -> assertTrue(
                    this.problems(entry.formatted("", " until=\"2027-02-14Z\"", purl)).getFirst()
                        .contains("end it within 90 days, on 2027-02-13 at the latest"), purl
                )
            )
        );
        List.of("15.12.2026", "2026-1-5", "2026-02-30").forEach(
            mistyped -> List.of("pkg:apk/alpine/zlib@1.3.2-r0", "pkg:generic/openjdk@25.0.5").forEach(
                purl -> assertEquals(
                    List.of(
                        "Dependency-Check suppression for " + purl + ": write its until date, or its group's, as"
                            + " YYYY-MM-DD"
                    ),
                    this.problems(entry.formatted(" until=\"" + mistyped + "\"", "", purl))
                )
            )
        );
        List.of("", " until=\"2999-01-01\"").forEach(
            end -> assertEquals(
                List.of(), this.problems(entry.formatted("", end, "pkg:maven/org.example/parser@1.0")),
                "an entry for a dependency may end late or never"
            )
        );
    }

    @SneakyThrows
    private List<String> problems(String content) {
        Path document = Files.writeString(this.directory.resolve("suppressions.xml"), content);
        return new SuppressionDocument(document).problems(TODAY);
    }
}

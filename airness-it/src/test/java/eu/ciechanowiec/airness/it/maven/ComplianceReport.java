package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.JsonText;
import eu.ciechanowiec.airness.it.Sbom;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * The compliance report a build published, copied aside before a later build of the same project replaces it.
 *
 * @param copy   the copy, which holds each report directory at the place it has in the project
 * @param commit the full hash of the commit the build judged
 */
record ComplianceReport(Consumer copy, String commit) {

    private static final String DIRECTORY = "target/compliance";
    private static final String HTML = ".html";
    private static final String PDF = ".pdf";
    private static final int SHORT_COMMIT = 12;
    private static final Pattern DATA = Pattern.compile(
        "<script type=\"application/json\" id=\"report-data\">(.*?)</script>", Pattern.DOTALL
    );
    private static final Pattern VERDICT = Pattern.compile(
        "<ul class=\"statements verdict\">(.*?)</ul>", Pattern.DOTALL
    );
    private static final Pattern COMPLIANT = Pattern.compile("compliant", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXTERNAL = Pattern.compile("<(?:script|link)[^>]+(?:src|href)=\"https?://");

    /**
     * Copies aside the report of a project and any its modules published.
     *
     * @param project the project
     * @param name    the name of the copy's directory, unique within the run
     * @param modules the directories of the modules
     * @return the report
     */
    static ComplianceReport of(Consumer project, String name, String... modules) {
        List<String> directories = Stream.concat(
            Stream.of(DIRECTORY), Stream.of(modules).map(module -> module + '/' + DIRECTORY)
        ).toList();
        String commit = project.run(name + "_commit", List.of("git", "rev-parse", "HEAD")).lines().getFirst();
        return new ComplianceReport(ConsumerSteps.copyAside(project, name, directories), commit);
    }

    /**
     * Whether a module published a report of its own beside the one of the reactor.
     *
     * @param module the module's directory
     * @return whether it did
     */
    boolean publishedBy(String module) {
        return Files.exists(this.copy.directory().resolve(module).resolve(DIRECTORY));
    }

    /**
     * The text of the HTML report.
     *
     * @return the text
     */
    @SneakyThrows
    String html() {
        return Files.readString(this.file(HTML));
    }

    /**
     * The table of components the HTML report embeds for its reader to save.
     *
     * @return the text of the table, a component a line
     */
    String csv() {
        return this.download("csv");
    }

    /**
     * The SBOM the HTML report embeds for its reader to save.
     *
     * @return the SBOM
     */
    Sbom sbom() {
        return Sbom.of(this.download("sbom"));
    }

    /**
     * Holds the report to one HTML and PDF pair that names its commit, states its verdict first, and says it is a
     * draft and no release evidence, as every report-only build writes it.
     */
    void assertDraftOfItsCommit() {
        String html = this.html();
        String name = this.file(HTML).getFileName().toString();
        assertAll(
            () -> assertTrue(new String(this.pdf(), StandardCharsets.ISO_8859_1).startsWith("%PDF-"), "the PDF"),
            () -> assertEquals(
                name.replace(HTML, PDF), this.file(PDF).getFileName().toString(), "the pair shares one name"
            ),
            () -> assertTrue(html.contains(this.commit), "the report names its source commit"),
            () -> assertTrue(name.contains(this.commit.substring(0, SHORT_COMMIT)), name),
            () -> assertTrue(html.contains(digest(this.download("sbom"))), "the digest is the embedded SBOM's"),
            () -> assertTrue(html.contains("Draft: not release evidence"), "the report calls itself a draft"),
            () -> assertTrue(html.contains("reported problems without failing on them"), "it names report-only mode"),
            () -> assertTrue(html.contains("p{margin:0 0 .9em;text-align:justify"), "the report justifies its prose"),
            () -> assertFalse(EXTERNAL.matcher(html).find(), "the report loads no external script or stylesheet")
        );
        assertVerdict(html);
    }

    private static void assertVerdict(String html) {
        Matcher found = VERDICT.matcher(html);
        String verdict = found.find() ? found.group(1) : "";
        assertAll(
            () -> assertFalse(verdict.isBlank(), "the report opens with its verdict statements"),
            () -> assertFalse(COMPLIANT.matcher(verdict).find(), "a draft calls no project compliant"),
            () -> assertEquals(
                html.contains("satisfy the policy this report states"), verdict.contains("<li class=\"fail\">"),
                "the draft banner and the verdict agree about the policy"
            ),
            () -> assertTrue(
                html.indexOf("class=\"statements verdict\"") < html.indexOf("id=\"toc\""),
                "the verdict precedes the contents"
            ),
            () -> assertFalse(
                html.contains("Every production artifact version ships a license file.")
                    && html.contains("No production dependency ships"),
                "the notices section contradicts itself"
            )
        );
    }

    private String download(String name) {
        Matcher data = DATA.matcher(this.html());
        assertTrue(data.find(), "the offline report embeds its downloads");
        return JsonText.read(data.group(1)).path(name).asText();
    }

    @SneakyThrows
    private byte[] pdf() {
        return Files.readAllBytes(this.file(PDF));
    }

    // The report directory holds one file of each kind and nothing else.
    @SneakyThrows
    private Path file(String extension) {
        try (Stream<Path> listed = Files.list(this.copy.directory().resolve(DIRECTORY))) {
            List<Path> files = listed.sorted().toList();
            assertEquals(
                List.of(HTML, PDF),
                files.stream().map(Path::toString).map(name -> name.substring(name.lastIndexOf('.'))).sorted().toList(),
                () -> "exactly one HTML and PDF report pair, found " + files
            );
            return files.stream().filter(file -> file.toString().endsWith(extension)).findFirst().orElseThrow();
        }
    }

    @SneakyThrows
    private static String digest(String text) {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))
        );
    }
}

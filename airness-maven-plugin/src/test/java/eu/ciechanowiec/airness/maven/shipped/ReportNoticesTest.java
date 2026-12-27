package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportNoticesTest {

    private static final String META_LICENSE = "META-INF/LICENSE";
    private static final String PUBLISHED = "Published license";
    private static final String NOTICE_TEXT = "Notice";
    private static final String NOTICE = "NOTICE";
    private static final String THIRD_PARTY = "ThirdPartyNotices.txt";
    private static final String BSD = "BSD";
    private static final int OVERSIZED = 4_194_305;
    private static final int LARGE = 343_249;
    private static final byte INVALID_UTF8 = (byte) 0xFF;

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void readsWarNoticesAndIgnoresDirectoryEntries() {
        Path jar = this.archive(Map.of("LICENSE/", new byte[0], NOTICE, bytes("war notice")));
        Path war = Files.copy(jar, this.directory.resolve("application.war"));
        assertEquals(Map.of(NOTICE, "war notice"), ReportNotices.read(war));
    }

    @Test
    void readsOnlyTextualLicenseAndNoticeEntries() {
        Path jar = this.archive(
            Map.of(
                META_LICENSE, bytes(PUBLISHED), "NOTICE.txt", bytes(NOTICE_TEXT),
                "license.key", bytes("private material"), "LICENSE-secret.txt", bytes("private material"),
                "../LICENSE", bytes("unsafe path"), "COPYING", new byte[] {0, 1}
            )
        );
        assertEquals(Map.of(META_LICENSE, PUBLISHED, "NOTICE.txt", NOTICE_TEXT), ReportNotices.read(jar));
    }

    /*
     * Each of these names is one the repackaging filter leaves out of a product, so its text reaches the reader
     * through the notices or not at all.
     */
    @Test
    void readsEveryLegalFileTheRepackagingFilterLeavesOut() {
        Path jar = this.archive(
            Map.of(
                "META-INF/AL2.0", bytes("Apache"), "META-INF/LGPL2.1", bytes("Lesser"), "META-INF/BSDL", bytes(BSD),
                "META-INF/LEGAL", bytes("Legal"), THIRD_PARTY, bytes("Notices"),
                "THIRD-PARTY.txt", bytes("Third party"), "README.md", bytes("Readme")
            )
        );
        assertEquals(
            Map.of(
                "META-INF/AL2.0", "Apache", "META-INF/LGPL2.1", "Lesser", "META-INF/BSDL", BSD, "META-INF/LEGAL",
                "Legal", THIRD_PARTY, "Notices", "THIRD-PARTY.txt", "Third party"
            ),
            ReportNotices.read(jar)
        );
    }

    @Test
    @SneakyThrows
    void refusesExternalLinksAndIgnoresNonArchives() {
        Path plain = Files.writeString(this.directory.resolve("library.pom"), "<project/>");
        assertEquals(Map.of(), ReportNotices.read(plain));
        Path link = Files.createSymbolicLink(this.directory.resolve("linked.jar"), plain);
        assertThrows(IllegalStateException.class, () -> ReportNotices.read(link));
        assertThrows(IllegalStateException.class, () -> ReportNotices.read(this.directory.resolve("missing.jar")));
    }

    @Test
    void omitsUndecodableEntries() {
        Path jar = this.archive(Map.of(NOTICE, new byte[] {INVALID_UTF8}, "COPYING", new byte[] {0, 1}));
        assertEquals(Map.of(), ReportNotices.read(jar));
    }

    // The size of the notices onnxruntime 1.29.0 ships at its root, which the repackaging filter drops.
    @Test
    void readsALargeLegalFile() {
        String text = "a".repeat(LARGE);
        Path jar = this.archive(Map.of(THIRD_PARTY, bytes(text)));
        assertEquals(Map.of(THIRD_PARTY, text), ReportNotices.read(jar));
    }

    /*
     * The repackaging filter drops a legal file at a generic path, so one the notices cannot read would reach the
     * reader nowhere: the build fails, naming the entry and the archive, rather than skipping it.
     */
    @Test
    void failsOnALegalFileTooLargeToRead() {
        Path jar = this.archive(Map.of(META_LICENSE, new byte[OVERSIZED], NOTICE, bytes(NOTICE_TEXT)));
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> ReportNotices.read(jar));
        String message = String.valueOf(failure.getMessage());
        assertTrue(message.contains("META-INF/LICENSE in " + jar), message);
    }

    @Test
    void ignoresAnOversizedFileThatIsNotALegalOne() {
        Path jar = this.archive(Map.of("model.bin", new byte[OVERSIZED], NOTICE, bytes(NOTICE_TEXT)));
        assertEquals(Map.of(NOTICE, NOTICE_TEXT), ReportNotices.read(jar));
    }

    // jruby-stdlib carries a Ruby class that lists licenses and a generator's template of a license file.
    @Test
    void readsNoSourceCodeOrTemplateAsALegalText() {
        Path jar = this.archive(
            Map.of(
                "META-INF/jruby.home/lib/ruby/stdlib/rubygems/util/licenses.rb", bytes("module Licenses"),
                "META-INF/jruby.home/lib/ruby/stdlib/bundler/templates/newgem/LICENSE.txt.tt", bytes("<%= year %>"),
                "templates/LICENSE.erb", bytes("<%= holder %>"), "org/sample/License.java", bytes("class License"),
                "org/sample/License.class", bytes("bytecode"), "scripts/license.js", bytes("export"),
                "scripts/license.ts", bytes("export"), "tools/license.py", bytes("import"),
                META_LICENSE, bytes(PUBLISHED)
            )
        );
        assertEquals(Map.of(META_LICENSE, PUBLISHED), ReportNotices.read(jar));
    }

    // Jackson names the legal files of the code it bundles after that code.
    @Test
    void readsALegalFileNamedAfterItsComponent() {
        Path jar = this.archive(
            Map.of(
                "META-INF/FastDoubleParser-LICENSE", bytes("MIT"), "META-INF/FastDoubleParser-ThirdParty-LICENSE",
                bytes(BSD), "META-INF/Schubfach-LICENSE", bytes("Schubfach"), "META-INF/jakarta.mail-NOTICE.txt",
                bytes("Mail"), "META-INF/Schubfach-README", bytes("Readme")
            )
        );
        assertEquals(
            Map.of(
                "META-INF/FastDoubleParser-LICENSE", "MIT", "META-INF/FastDoubleParser-ThirdParty-LICENSE", BSD,
                "META-INF/Schubfach-LICENSE", "Schubfach", "META-INF/jakarta.mail-NOTICE.txt", "Mail"
            ),
            ReportNotices.read(jar)
        );
    }

    @SneakyThrows
    private Path archive(Map<String, byte[]> entries) {
        Path file = this.directory.resolve("library.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                write(zip, entry);
            }
        }
        return file;
    }

    @SneakyThrows
    private static void write(ZipOutputStream zip, Map.Entry<String, byte[]> entry) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue());
        zip.closeEntry();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}

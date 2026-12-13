package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A finished archive that embeds third-party dependencies carries the generated notices and none of their license
 * files at a generic path, and ships LGPL code only as its own unmodified archive.
 */
class ArtifactLicensingTest {

    private static final String GENERIC = "Third-party license files at a generic archive path (exclude them from "
        + "repackaging; the generated THIRD-PARTY-NOTICES.txt carries their texts)";
    private static final String DOCUMENTATION = "Third-party documentation at a generic archive path (exclude it from "
        + "repackaging; it describes a dependency rather than the product)";
    private static final String UNNOTICED
        = "Embedded dependencies without the generated third-party notices and product license";
    private static final String MERGED
        = "LGPL code merged into the archive rather than shipped as its own unmodified file";
    private static final String NOTICES = "META-INF/THIRD-PARTY-NOTICES.txt";
    private static final String GENERATED = "THIRD-PARTY NOTICES\nlibrary\n";
    private static final String CLASS = "org/library/Library.class";
    private static final String BYTECODE = "bytecode";
    private static final String LGPL = "org.library:library:jar:1.0";
    private static final String OWN_LICENSE = "own terms";

    @TempDir
    private Path directory;

    @Test
    void refusesADependencyLicenseFileAtTheArchiveRootOrDirectlyInMetaInf() {
        Map<String, String> published = Map.of(
            CLASS, BYTECODE, "META-INF/LICENSE", "Apache License",
            "THIRD-PARTY.txt", "The project has no dependencies.",
            "META-INF/licenses/library.txt", "MIT", "META-INF/NOTICE.md", "N"
        );
        Path vendor = this.archive(published);
        Map<String, String> shipped = new LinkedHashMap<>(published);
        shipped.put(NOTICES, GENERATED);
        assertEquals(
            List.of("META-INF/LICENSE", "META-INF/NOTICE.md", "THIRD-PARTY.txt"),
            offences(this.check(this.archive(shipped), vendor, GENERATED, Map.of()), GENERIC).stream().sorted()
                .toList(),
            "a license file in a directory of its own names its component, and one at a generic path does not"
        );
    }

    /*
     * The names a library gives the license it holds, a camel-cased notices file, a legal file named after its
     * component and a documentation file all read as the product's own at the root or directly in META-INF, where two
     * releases of one library overwrite each other. A library's documentation inside a directory of its own says
     * whose it is.
     */
    @Test
    void refusesEveryForeignLegalAndDocumentationNameAtAGenericPath() {
        Map<String, String> published = foreignAndAttributed();
        Path vendor = this.archive(published);
        Map<String, String> shipped = new LinkedHashMap<>(published);
        shipped.put(NOTICES, GENERATED);
        List<Findings> findings = this.check(this.archive(shipped), vendor, GENERATED, Map.of());
        assertAll(
            () -> assertEquals(
                List.of(
                    "META-INF/AL2.0", "META-INF/BSDL", "META-INF/FastDoubleParser-LICENSE", "META-INF/LEGAL",
                    "META-INF/LGPL2.1", "ThirdPartyNotices.txt"
                ),
                offences(findings, GENERIC).stream().sorted().toList()
            ),
            () -> assertEquals(
                List.of("GIT_COMMIT_ID", "Privacy.md", "README.md"),
                offences(findings, DOCUMENTATION).stream().sorted().toList()
            )
        );
    }

    @Test
    void leavesTheModulesOwnLicenseFileAlone() {
        Path shipped = this.archive(Map.of("META-INF/LICENSE", OWN_LICENSE, "com/example/Own.class", BYTECODE));
        assertTrue(this.check(shipped, List.of(), ArtifactNotices.NONE).stream().allMatch(Findings::clean));
    }

    @Test
    void readsASiblingModulesBytesAsTheProjectsOwn() {
        this.archive(Map.of(CLASS, BYTECODE, "META-INF/LICENSE", OWN_LICENSE));
        Path shipped = this.archive(Map.of(CLASS, BYTECODE, "META-INF/LICENSE", OWN_LICENSE));
        assertTrue(
            new ArtifactLicensing(
                shipped, new ModuleOutput(this.directory.resolve("main"), this.directory.resolve("test")),
                new ArtifactNotices("", Map.of(), List.of())
            ).findings().stream().allMatch(Findings::clean),
            "an archive of the project's own group, which the third-party archives leave out, needs no notices"
        );
    }

    @Test
    void requiresTheGeneratedNoticesInAnArchiveEmbeddingDependencyEntries() {
        Path vendor = this.archive(Map.of(CLASS, BYTECODE));
        Path bare = this.archive(Map.of(CLASS, BYTECODE));
        Path stale = this.archive(Map.of(CLASS, BYTECODE, NOTICES, "THIRD-PARTY NOTICES\nother\n"));
        Path carried = this.archive(Map.of(CLASS, BYTECODE, NOTICES, GENERATED));
        assertAll(
            () -> assertEquals(
                1, offences(this.check(bare, vendor, "", Map.of()), UNNOTICED).size(),
                "an archive the notices goal did not recognize as repackaged still embeds"
            ),
            () -> assertEquals(1, offences(this.check(stale, vendor, GENERATED, Map.of()), UNNOTICED).size()),
            () -> assertEquals(List.of(), offences(this.check(carried, vendor, GENERATED, Map.of()), UNNOTICED))
        );
    }

    @Test
    void requiresTheGeneratedProductLicenseBesideTheNotices() {
        String license = "consumer 1.0\n\nLicensed under MIT-0.\n";
        String path = "META-INF/PRODUCT-LICENSE.txt";
        Path vendor = this.archive(Map.of(CLASS, BYTECODE));
        ArtifactNotices generated = new ArtifactNotices(GENERATED, Map.of(), List.of(vendor), List.of(), license);
        Path bare = this.archive(Map.of(CLASS, BYTECODE, NOTICES, GENERATED));
        Path stale = this.archive(Map.of(CLASS, BYTECODE, NOTICES, GENERATED, path, "consumer 0.9\n"));
        Path carried = this.archive(Map.of(CLASS, BYTECODE, NOTICES, GENERATED, path, license));
        Path boot = this.nesting(
            vendor, Map.of("BOOT-INF/classes/" + NOTICES, GENERATED, "BOOT-INF/classes/" + path, license)
        );
        String offence = path + " is missing or differs from the generated target/airness/notices/PRODUCT-LICENSE.txt,"
            + " though the archive embeds dependencies such as " + CLASS;
        assertAll(
            () -> assertEquals(List.of(offence), offences(this.check(bare, List.of(vendor), generated), UNNOTICED)),
            () -> assertEquals(List.of(offence), offences(this.check(stale, List.of(vendor), generated), UNNOTICED)),
            () -> assertEquals(List.of(), offences(this.check(carried, List.of(vendor), generated), UNNOTICED)),
            () -> assertEquals(List.of(), offences(this.check(boot, List.of(vendor), generated), UNNOTICED))
        );
    }

    @Test
    void readsAWholeNestedDependencyArchiveAsEmbeddedAndAcceptsBootsNoticesPath() {
        Path vendor = this.archive(Map.of(CLASS, BYTECODE));
        Path bare = this.nesting(vendor, Map.of());
        Path carried = this.nesting(vendor, Map.of("BOOT-INF/classes/" + NOTICES, GENERATED));
        assertAll(
            () -> assertEquals(1, offences(this.check(bare, vendor, GENERATED, Map.of()), UNNOTICED).size()),
            () -> assertEquals(List.of(), offences(this.check(carried, vendor, GENERATED, Map.of()), UNNOTICED))
        );
    }

    @Test
    void acceptsAnLgplLibraryNestedWholeAndRefusesItShadedOrRelocated() {
        Path library = this.archive(Map.of(CLASS, BYTECODE, "org/library/messages.properties", "key=value"));
        Map<Path, String> lgplOnly = Map.of(library, LGPL);
        Path nested = this.nesting(library, Map.of("BOOT-INF/classes/" + NOTICES, GENERATED));
        Path shaded = this.archive(Map.of(CLASS, BYTECODE, NOTICES, GENERATED));
        Path relocated = this.archive(Map.of("com/example/shaded/" + CLASS, "rewritten", NOTICES, GENERATED));
        assertAll(
            () -> assertEquals(List.of(), offences(this.check(nested, library, GENERATED, lgplOnly), MERGED)),
            () -> assertEquals(
                List.of(LGPL + ": its entries are shaded into the archive, such as " + CLASS),
                offences(this.check(shaded, library, GENERATED, lgplOnly), MERGED)
            ),
            () -> assertEquals(
                List.of(LGPL + ": its classes are relocated into the archive, such as com/example/shaded/" + CLASS),
                offences(this.check(relocated, library, GENERATED, lgplOnly), MERGED),
                "a relocated class is a modified library, whatever bytes the relocation wrote"
            )
        );
    }

    @Test
    void refusesAnLgplLibraryTheShadeRelocationPatternsRename() {
        Path library = this.archive(Map.of(CLASS, BYTECODE));
        Path renamed = this.archive(Map.of("com/example/shaded/Library.class", "rewritten", NOTICES, GENERATED));
        ArtifactNotices relocating = new ArtifactNotices(
            GENERATED, Map.of(library, LGPL), List.of(library), List.of("org/library/")
        );
        assertEquals(
            List.of(LGPL + ": the packaging relocates its classes under org/library/"),
            offences(this.check(renamed, List.of(library), relocating), MERGED),
            "a relocation that replaces the package leaves no name to recognize, so its pattern answers"
        );
    }

    @Test
    void readsTheModulesOwnClassesUnderBootAsNoRelocation() {
        Path library = this.archive(Map.of(CLASS, BYTECODE));
        Path own = new ArchiveFixture(this.directory).output("main", CLASS, "own");
        Path shipped = this.archive(Map.of("BOOT-INF/classes/" + CLASS, "own"));
        List<Findings> findings = new ArtifactLicensing(
            shipped, new ModuleOutput(own, this.directory.resolve("test")),
            new ArtifactNotices("", Map.of(library, LGPL), List.of(library))
        ).findings();
        assertEquals(List.of(), offences(findings, MERGED));
    }

    // What a library publishes beside its classes: files that read as the product's own, and attributed ones.
    private static Map<String, String> foreignAndAttributed() {
        Map<String, String> published = new LinkedHashMap<>();
        published.put(CLASS, BYTECODE);
        published.put("ThirdPartyNotices.txt", "notices of the runtime");
        published.put("META-INF/AL2.0", "Apache License 2.0");
        published.put("META-INF/LGPL2.1", "Lesser General Public License");
        published.put("META-INF/BSDL", "BSD License");
        published.put("META-INF/LEGAL", "legal notes");
        published.put("README.md", "about the library");
        published.put("Privacy.md", "privacy of the library");
        published.put("GIT_COMMIT_ID", "abc123");
        published.put("META-INF/FastDoubleParser-LICENSE", "MIT");
        published.put("gems/library/README.md", "about the gem");
        published.put("en-token.bin", "model");
        return published;
    }

    // The vendor is a third-party dependency, resolved and so offered to the packaging plugin.
    private List<Findings> check(Path jar, Path vendor, String notices, Map<Path, String> lgplOnly) {
        return this.check(jar, List.of(vendor), new ArtifactNotices(notices, lgplOnly, List.of(vendor)));
    }

    // Every rule reads the third-party archives the notices name, so the vendored list is the notices' own.
    private List<Findings> check(Path jar, Collection<Path> vendored, ArtifactNotices notices) {
        assertEquals(List.copyOf(vendored), notices.thirdParty());
        return new ArtifactLicensing(
            jar, new ModuleOutput(this.directory.resolve("main"), this.directory.resolve("test")), notices
        ).findings();
    }

    private Path archive(Map<String, String> entries) {
        return new ArchiveFixture(this.directory).jar(entries);
    }

    // A Spring Boot archive, which nests each dependency's archive whole under BOOT-INF/lib.
    @SneakyThrows
    private Path nesting(Path library, Map<String, String> entries) {
        Map<String, byte[]> all = new LinkedHashMap<>();
        all.put("BOOT-INF/lib/library-1.0.jar", Files.readAllBytes(library));
        entries.forEach((name, text) -> all.put(name, text.getBytes(StandardCharsets.UTF_8)));
        Path jar = this.directory.resolve("boot-" + all.size() + '-' + entries.hashCode() + ".jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            all.forEach((name, bytes) -> write(output, name, bytes));
        }
        return jar;
    }

    @SneakyThrows
    private static void write(JarOutputStream output, String name, byte[] bytes) {
        output.putNextEntry(new JarEntry(name));
        output.write(bytes);
        output.closeEntry();
    }

    private static List<String> offences(Collection<Findings> findings, String headline) {
        return ArchiveFixture.offences(findings, headline);
    }
}

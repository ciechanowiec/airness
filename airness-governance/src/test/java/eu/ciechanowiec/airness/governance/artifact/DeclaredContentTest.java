package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import eu.ciechanowiec.airness.governance.Findings;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A third-party file an archive packs lies beside its declaration and is named by the notices of the product, whichever
 * module or repository packed it.
 */
class DeclaredContentTest {

    private static final String FONT = "fonts/sample.ttf";
    private static final String SIDECAR = FONT + ".license";
    private static final String OFL = declaration("OFL-1.1");
    private static final String BYTES = "font";
    private static final String NOTICES = "META-INF/licenses/com.example.library/THIRD-PARTY-NOTICES.txt";
    private static final String TEXT = "THIRD-PARTY NOTICES\nsample.ttf\n";
    private static final String NAME = "sample.ttf";
    private static final List<String> OWN = List.of("MIT");
    private static final DeclaredContent.Declared LIBRARY = new DeclaredContent.Declared(
        Map.of(FONT, OFL), Set.of(NAME), OWN, Map.of(NOTICES, TEXT)
    );

    @TempDir
    private Path directory;

    @Test
    void acceptsALibraryThatPacksTheFileItsDeclarationAndItsNotices() {
        assertTrue(
            this.library(Map.of(FONT, BYTES, SIDECAR, OFL, NOTICES, TEXT)).stream().allMatch(Findings::clean)
        );
    }

    @Test
    void refusesALibraryThatLeavesTheDeclarationAndTheNoticesOut() {
        List<Findings> findings = this.library(Map.of(FONT, BYTES));
        assertAll(
            () -> assertEquals(List.of(FONT), findings.getFirst().offences()),
            () -> assertEquals(List.of(NOTICES), findings.getLast().offences())
        );
    }

    @Test
    void refusesChangedNoticesAndAPackedFileNoNoticesWereWrittenFor() {
        assertEquals(
            List.of(NOTICES),
            this.library(Map.of(FONT, BYTES, SIDECAR, OFL, NOTICES, "changed")).getLast().offences()
        );
        assertEquals(
            List.of(FONT + ": the archive carries no notices"),
            this.check(
                this.jar(Map.of(FONT, BYTES, SIDECAR, OFL)), List.of(), List.of(),
                new DeclaredContent.Declared(Map.of(FONT, OFL), Set.of(NAME), OWN, Map.of())
            ).getLast().offences()
        );
    }

    @Test
    void passesOverADeclaredFileTheArchiveLeavesOut() {
        assertTrue(this.library(Map.of(NOTICES, TEXT)).stream().allMatch(Findings::clean));
    }

    @Test
    void readsAFileSpringBootRelocates() {
        Path application = this.jar(
            Map.of(
                "BOOT-INF/classes/" + FONT, BYTES, "BOOT-INF/classes/" + SIDECAR, OFL,
                "META-INF/THIRD-PARTY-NOTICES.txt", TEXT
            )
        );
        assertTrue(
            this.check(
                application, List.of(), List.of(),
                new DeclaredContent.Declared(Map.of(FONT, OFL), Set.of(NAME), OWN, Map.of())
            ).stream().allMatch(Findings::clean)
        );
    }

    @Test
    void refusesAFileOfASiblingTheNoticesLeaveOutAndNamesItOnce() {
        Path sibling = this.jar(Map.of(FONT, BYTES, SIDECAR, OFL));
        Path product = this.jar(Map.of(FONT, BYTES, SIDECAR, OFL, "com/example/Main.class", "main"));
        assertEquals(
            List.of(FONT), this.check(product, List.of(sibling), List.of(), product(Set.of())).get(1).offences()
        );
        assertEquals(
            List.of(FONT),
            this.check(this.jar(Map.of("a", "b")), List.of(sibling), List.of(), product(Set.of())).get(1).offences(),
            "a sibling nested whole ships its files as well"
        );
        assertTrue(
            this.check(product, List.of(sibling), List.of(), product(Set.of(NAME))).get(1).clean(),
            "the notices name the file by its name"
        );
    }

    @Test
    void leavesTheProjectsOwnFilesAndThoseOfADependencyAlone() {
        String own = "own.ttf";
        Path dependency = this.jar(Map.of(FONT, BYTES, SIDECAR, OFL));
        Path product = this.jar(
            Map.of(FONT, BYTES, SIDECAR, OFL, own, BYTES, own + ".license", declaration("MIT"))
        );
        assertTrue(
            this.check(product, List.of(), List.of(dependency), product(Set.of())).get(1).clean(),
            "a dependency is named itself, and a file under the project's own license is its own work"
        );
    }

    @Test
    void refusesADeclarationThatStatesAnotherLicenseThanTheModuleDeclares() {
        assertEquals(
            List.of(FONT),
            this.library(Map.of(FONT, BYTES, SIDECAR, declaration("MIT"), NOTICES, TEXT)).getFirst().offences()
        );
    }

    @Test
    void knowsAFileABundlerRenamedByItsDigest() {
        String renamed = "assets/sample-a1b2c3.ttf";
        Path product = this.jar(Map.of(renamed, BYTES, renamed + ".license", OFL));
        String digest = sha256("another font");
        assertEquals(
            List.of(renamed), this.check(product, List.of(), List.of(), product(Set.of(digest))).get(1).offences()
        );
        assertTrue(
            this.check(product, List.of(), List.of(), product(Set.of(sha256(BYTES)))).get(1).clean()
        );
    }

    @Test
    void asksOnlyAnAttachedArchiveThatPacksAFileForItsNotices() {
        Path client = this.jar(Map.of("com/example/Client.class", "client"));
        assertTrue(attached(client).stream().allMatch(Findings::clean));
        assertEquals(List.of(NOTICES), attached(this.jar(Map.of(FONT, BYTES, SIDECAR, OFL))).getLast().offences());
        assertEquals(
            List.of(NOTICES), this.check(client, List.of(), List.of(), LIBRARY).getLast().offences(),
            "the library's own archive carries them, whatever it packs"
        );
    }

    @Test
    void leavesAFileOfADependencyASiblingShadesAlone() {
        Path dependency = this.jar(Map.of(FONT, BYTES, SIDECAR, OFL));
        Path sibling = this.jar(Map.of(FONT, BYTES, SIDECAR, OFL, "com/example/Core.class", "core"));
        assertTrue(
            this.check(this.jar(Map.of("a", "b")), List.of(sibling), List.of(dependency), product(Set.of())).get(1)
                .clean()
        );
    }

    private static List<Findings> attached(Path archive) {
        return new DeclaredContent(
            new DeclaredContent.Archives(archive, List.of(), List.of()), LIBRARY, true
        ).findings();
    }

    private static String sha256(String text) {
        return FileDigest.of(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private List<Findings> library(Map<String, String> entries) {
        return this.check(
            this.jar(entries), List.of(), List.of(),
            LIBRARY
        );
    }

    private static DeclaredContent.Declared product(Set<String> named) {
        return new DeclaredContent.Declared(Map.of(), named, OWN, Map.of());
    }

    private List<Findings> check(
        Path archive, List<Path> siblings, List<Path> thirdParty, DeclaredContent.Declared declared
    ) {
        return new DeclaredContent(
            new DeclaredContent.Archives(archive, siblings, thirdParty), declared, false
        ).findings();
    }

    private Path jar(Map<String, String> entries) {
        return new ArchiveFixture(this.directory).jar(entries);
    }

    private static String declaration(String license) {
        return "SPDX-FileCopyrightText: 2020 Sample Author\nSPDX-License-Identifier: " + license + "\n";
    }
}

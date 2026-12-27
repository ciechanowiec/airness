package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.artifact.DeclaredContent;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A module packs each third-party file with its declaration, and a library packs notices of those files alone, in a
 * directory named after it.
 */
class LibraryNoticesTest {

    private static final String SIDECAR
        = "SPDX-FileCopyrightText: 2020 Sample Author\nSPDX-License-Identifier: OFL-1.1\n";
    private static final String FONT = "src/main/resources/sample.ttf";
    private static final String BYTES = "font";
    private static final String FIXTURE = "src/test/resources/unpacked.ttf";
    private static final String NOTICES = "META-INF/licenses/com.example.product/THIRD-PARTY-NOTICES.txt";
    private static final String PRODUCT = "META-INF/licenses/com.example.product/PRODUCT-LICENSE.txt";
    private static final ReportLicensePolicy POLICY = new ReportLicensePolicy(Set.of("OFL-1.1", "MIT"), Map.of());
    private static final ProductLicense LICENSE = new ProductLicense(
        "product", "1.0.0", List.of("MIT"), "Sample Owner", "2026", Map.of()
    );

    @TempDir
    private Path directory;

    @BeforeEach
    @SneakyThrows
    void declareTwoFontsAndPackOne() {
        FixtureGit.run(Files.createDirectories(this.root()), "init", "--quiet");
        this.write(".gitignore", "target/\n");
        this.write(FONT, BYTES);
        this.write(FONT + ".license", SIDECAR);
        this.write(FIXTURE, "fixture");
        this.write(FIXTURE + ".license", SIDECAR);
        this.write("target/classes/fonts/sample.ttf", BYTES);
        this.write("target/classes/fonts/unpacked.ttf", "other bytes under the name of a fixture");
    }

    @Test
    void packsTheDeclarationAndNoticesOfThePackedFileAlone() {
        this.place(new Plugin());
        assertAll(
            () -> assertEquals(SIDECAR, this.read("fonts/sample.ttf.license")),
            () -> assertFalse(Files.exists(this.output().resolve("fonts/unpacked.ttf.license"))),
            () -> assertTrue(this.read(NOTICES).contains("sample.ttf")),
            () -> assertFalse(this.read(NOTICES).contains("unpacked.ttf")),
            () -> assertEquals(LICENSE.text(), this.read(PRODUCT)),
            () -> assertEquals(
                Set.of("fonts/sample.ttf"), this.declared().packed().keySet(), "the check reads back what was packed"
            ),
            () -> assertEquals(Set.of(NOTICES, PRODUCT), this.declared().notices().keySet())
        );
    }

    @Test
    void placesNoLibraryNoticesInAModuleThatRepackages() {
        Plugin shade = new Plugin();
        shade.setGroupId("org.apache.maven.plugins");
        shade.setArtifactId("maven-shade-plugin");
        this.place(shade);
        assertTrue(Files.exists(this.output().resolve("fonts/sample.ttf.license")));
        assertFalse(Files.exists(this.output().resolve(NOTICES)), "the product's own notices name the file");
    }

    @Test
    @SneakyThrows
    void removesTheNoticesOfALibraryThatPacksNothingAnyMore() {
        this.place(new Plugin());
        Files.delete(this.output().resolve("fonts/sample.ttf"));
        this.place(new Plugin());
        assertFalse(Files.exists(this.output().resolve(NOTICES)));
        assertFalse(Files.exists(this.output().resolve(PRODUCT)));
    }

    @Test
    void knowsACommittedFileABundlerRenamedAndNoEmptyFile() {
        this.write("src/main/resources/empty.ttf", "");
        this.write("src/main/resources/empty.ttf.license", SIDECAR);
        this.write("target/classes/assets/sample-a1b2c3.ttf", BYTES);
        this.write("target/classes/assets/nothing.txt", "");
        this.place(new Plugin());
        assertEquals(Set.of("fonts/sample.ttf", "assets/sample-a1b2c3.ttf"), this.declared().packed().keySet());
        assertEquals(SIDECAR, this.read("assets/sample-a1b2c3.ttf.license"));
        assertTrue(this.read(NOTICES).contains("sample.ttf"));
    }

    @Test
    void packsNoTestFixtureEvenOneThatHoldsTheBytesOfAPackedFile() {
        this.write(FIXTURE, BYTES);
        this.write("child/src/test/resources/nested.ttf", BYTES);
        this.write("child/src/test/resources/nested.ttf.license", SIDECAR);
        assertEquals(
            List.of(FONT), DeclaredFiles.of(this.module(new Plugin())).stream().map(DeclaredFile::name).toList()
        );
    }

    @Test
    void replacesTheDeclarationAnEarlierBuildLeft() {
        this.write("target/classes/fonts/sample.ttf.license", SIDECAR.replace("OFL-1.1", "MIT"));
        this.place(new Plugin());
        assertEquals(SIDECAR, this.read("fonts/sample.ttf.license"));
    }

    @Test
    void takesTheDeclarationThatLiesBesideACopyWhenTwoFilesHoldItsBytes() {
        String other = SIDECAR.replace("Sample Author", "Other Author");
        this.write("src/main/resources/another.ttf", BYTES);
        this.write("src/main/resources/another.ttf.license", other);
        this.write("target/classes/assets/copy.ttf", BYTES);
        this.write("target/classes/assets/copy.ttf.license", other);
        this.place(new Plugin());
        assertEquals(SIDECAR, this.read("fonts/sample.ttf.license"), "otherwise the file of the same name is taken");
        assertEquals(other, this.read("assets/copy.ttf.license"));
    }

    @Test
    void knowsADownloadedFileByItsNameAndNoEmbeddedComponentAsAFile() {
        this.write("src/main/downloads/model.onnx.license", SIDECAR);
        this.write("src/main/embedded/kit-1.0.0.gem.license", SIDECAR);
        this.write("target/classes/models/model.onnx", "downloaded bytes");
        this.write("target/classes/kit-1.0.0.gem", "a file under the name of a component");
        Xpp3Dom address = new Xpp3Dom("url");
        address.setValue("https://models.example.invalid/files/48213?download=true");
        Xpp3Dom name = new Xpp3Dom("outputFileName");
        name.setValue("model.onnx");
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        configuration.addChild(address);
        configuration.addChild(name);
        PluginExecution execution = new PluginExecution();
        execution.addGoal("wget");
        execution.setConfiguration(configuration);
        Plugin download = new Plugin();
        download.setGroupId("io.github.download-maven-plugin");
        download.setArtifactId("download-maven-plugin");
        download.addExecution(execution);
        assertEquals(
            Set.of("fonts/sample.ttf", "models/model.onnx"),
            PackedFiles.in(this.module(download), this.output()).keySet()
        );
        this.place(download);
        assertEquals(SIDECAR, this.read("models/model.onnx.license"));
    }

    @Test
    void readsANamedFileBackByItsDigestAndByItsNameOnlyWithoutOne() {
        List<ObjectNode> named = List.of(
            entry("sample.ttf").put(GeneratedNotices.DIGEST, "ab12"), entry("model.onnx"),
            GeneratedNotices.location(GeneratedNotices.NPM).put(GeneratedNotices.NAME, "pkg:npm/left-pad@1.3.0")
        );
        new GeneratedNotices(this.root().resolve("target")).write("notices", "license", named, List.of());
        assertEquals(
            Set.of("ab12", "model.onnx"), this.declared().named(),
            "a name alone would let another file of the same name pass"
        );
    }

    private static ObjectNode entry(String file) {
        return GeneratedNotices.location(GeneratedNotices.FILE).put(GeneratedNotices.NAME, "resources/" + file)
            .put(GeneratedNotices.FILE_NAME, file);
    }

    // Reading the working tree starts a Git process, which a module of thousands of classes must not do for each.
    @Test
    void readsTheWorkingTreeOnceHoweverManyFilesTheOutputHolds() {
        IntStream.range(0, 2000).forEach(index -> this.write("target/classes/org/C" + index + ".class", "c" + index));
        MavenProject module = this.module(new Plugin());
        assertTimeout(
            Duration.ofSeconds(10),
            () -> assertEquals(Set.of("fonts/sample.ttf"), PackedFiles.in(module, this.output()).keySet())
        );
    }

    @Test
    void packsNothingWithoutOutput() {
        assertEquals(Map.of(), PackedFiles.in(this.module(new Plugin()), this.root().resolve("absent")));
    }

    private void place(Plugin plugin) {
        MavenProject module = this.module(plugin);
        Artifact sibling = ShippedFixtures.artifact("com.example:sibling:1.0.0", null);
        Stream<ShippedComponent> own = DeclaredFiles.of(module).stream().map(
            file -> new ShippedComponent(file.component(), GeneratedNotices.location(GeneratedNotices.FILE))
        );
        ShippedComponent carried = new ShippedComponent(
            DeclaredFiles.of(module).getFirst().component(), GeneratedNotices.location(GeneratedNotices.NPM)
        );
        ListedComponent.carrier(carried.location(), Optional.of(sibling));
        new LibraryNotices(module, this.output()).place(
            Stream.concat(own, Stream.of(carried)).toList(), POLICY, LICENSE
        );
    }

    private DeclaredContent.Declared declared() {
        return PackagedNotices.declared(this.module(new Plugin()), this.output());
    }

    private MavenProject module(Plugin plugin) {
        MavenProject module = ShippedFixtures.project(this.root(), plugin);
        module.getBuild().setDirectory(this.root().resolve("target").toString());
        return module;
    }

    // Git names the working tree by its real path, which a temporary directory on macOS reaches through a link.
    @SneakyThrows
    private Path root() {
        return this.directory.toRealPath().resolve("module");
    }

    private Path output() {
        return this.root().resolve("target/classes");
    }

    @SneakyThrows
    private String read(String entry) {
        return Files.readString(this.output().resolve(entry));
    }

    @SneakyThrows
    private void write(String path, String text) {
        Path file = this.root().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}

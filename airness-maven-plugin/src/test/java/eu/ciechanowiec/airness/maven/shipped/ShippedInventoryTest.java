package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.artifact.FileDigest;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.FixtureGit;
import eu.ciechanowiec.airness.maven.NpmFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.License;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A product ships what its sibling modules bring as well as what it brings itself, whether the build holds the sibling
 * or resolved it from a repository, and what the Spring Boot plugin adds.
 */
class ShippedInventoryTest {

    private static final String BOOT = "org.springframework.boot";
    private static final String PAD = "pkg:npm/left-pad@1.3.0";
    private static final String SIDECAR
        = "SPDX-FileCopyrightText: 2020 Sample Author\nSPDX-License-Identifier: OFL-1.1\n";
    private static final String MIT = "MIT";
    private static final String FONT = "fonts/sample.ttf";
    private static final String SHOP = "shop";
    private static final String RELEASE = "1";
    private static final String PACKED = "com.example:shop:jar:1/" + FONT;
    private static final ReportLicensePolicy POLICY = new ReportLicensePolicy(
        Set.of(MIT, "OFL-1.1", "Apache-2.0", "SSPL-1.0", "MPL-2.0"), Map.of()
    );

    @TempDir
    private Path directory;

    @Test
    void readsWhatASiblingTheBuildHoldsBringsFromItsProject() {
        MavenProject sibling = this.sibling();
        List<ShippedComponent> shipped = this.read(this.product(this.published(Map.of())), sibling);
        Map<String, ListedComponent> listed = listed(shipped);
        assertAll(
            () -> assertEquals(Set.of(PAD, "src/main/resources/" + FONT), listed.keySet()),
            () -> assertEquals(SHOP, component(listed, PAD).carrier().orElseThrow().artifact()),
            () -> assertEquals(
                "shop:web", shipped.getFirst().location().path("project").asText(),
                "no gate of the product's own node projects takes the package for one of theirs"
            ),
            () -> assertEquals(
                FileDigest.of(sibling.getBasedir().toPath().resolve("src/main/resources").resolve(FONT)),
                component(listed, "src/main/resources/" + FONT).file().digest()
            )
        );
    }

    @Test
    @SneakyThrows
    void readsWhatAPublishedSiblingBringsFromItsArchiveAndItsSbom() {
        this.publish(
            "-cyclonedx.json",
            """
                {"metadata": {"component": {"bom-ref": "root"}}, "components": [
                  {"name": "left-pad", "version": "1.3.0", "purl": "pkg:npm/left-pad@1.3.0",
                   "licenses": [{"license": {"id": "MIT"}}]},
                  {"group": "@scope", "name": "kit", "version": "2.0.0", "purl": "pkg:npm/%40scope/kit@2.0.0",
                   "licenses": [{"expression": "MIT OR Apache-2.0"}]},
                  {"group": "org.library", "name": "library", "version": "1",
                   "purl": "pkg:maven/org.library/library@1"}
                ], "dependencies": [{"ref": "root", "dependsOn": ["pkg:npm/left-pad@1.3.0"]},
                  {"ref": "pkg:npm/left-pad@1.3.0", "dependsOn": ["pkg:npm/%40scope/kit@2.0.0"]}]}
                """
        );
        MavenProject product = this.product(
            this.published(
                Map.of(
                    FONT, "font", FONT + ".license", SIDECAR, "own.ttf", "own",
                    "own.ttf.license", SIDECAR.replace("OFL-1.1", "Ruby")
                )
            )
        );
        List<ShippedComponent> shipped = this.read(product);
        Map<String, ListedComponent> listed = listed(shipped);
        assertAll(
            () -> assertEquals(Set.of(PAD, "pkg:npm/%40scope/kit@2.0.0", PACKED), listed.keySet()),
            () -> assertEquals("sample.ttf", component(listed, PACKED).file().name()),
            () -> assertTrue(component(listed, PAD).edges().direct()),
            () -> assertEquals(List.of("pkg:npm/%40scope/kit@2.0.0"), component(listed, PAD).edges().requires()),
            () -> assertEquals("MIT OR Apache-2.0", component(listed, "pkg:npm/%40scope/kit@2.0.0").license()),
            () -> assertEquals("@scope/kit", shipped.getLast().location().path("package").asText())
        );
    }

    @Test
    void namesNothingOfAPublishedSiblingThatPublishedNoSbomAndDeclaresNoFile() {
        this.publish("", "");
        assertEquals(List.of(), this.read(this.product(this.published(Map.of("A.class", "a")))));
    }

    @Test
    void namesWhereACopyleftDependencyKeepsItsSourceAndWhoHoldsTheRightsToAnMitOne() {
        this.publish("org.copyleft", "copyleft", RELEASE, "MPL-2.0");
        this.publish("org.permissive", "permissive", RELEASE, MIT);
        this.publish("org.texted", "texted", RELEASE, MIT);
        MavenProject product = this.product(
            this.dependency("org.copyleft:copyleft:1", Map.of("A.class", "a")),
            this.dependency("org.permissive:permissive:1", Map.of("B.class", "b")),
            this.dependency("org.texted:texted:1", Map.of("META-INF/LICENSE", "Copyright 2020 Sample Author"))
        );
        Map<String, NoticeComponent> named = this.read(product).stream().map(ShippedComponent::notice)
            .collect(Collectors.toMap(NoticeComponent::name, Function.identity()));
        assertAll(
            () -> assertEquals(
                "the Maven Central artifact org.copyleft:copyleft:jar:sources:1",
                notice(named, "org.copyleft:copyleft:jar:1").source()
            ),
            () -> assertEquals(
                Set.of(NoticeComponent.SOURCE_COPYRIGHTS),
                notice(named, "org.permissive:permissive:jar:1").notices().keySet()
            ),
            () -> assertEquals(
                Map.of("META-INF/LICENSE", "Copyright 2020 Sample Author"),
                notice(named, "org.texted:texted:jar:1").notices(), "a component's own license file is enough"
            )
        );
    }

    @Test
    void keepsTheFilesTwoPublishedSiblingsPackUnderOneNameApart() {
        this.publish("com.example", SHOP, RELEASE, MIT);
        this.publish("com.example", "store", RELEASE, MIT);
        List<ShippedComponent> shipped = this.read(
            this.product(
                this.published(Map.of(FONT, "one", FONT + ".license", SIDECAR)),
                this.dependency("com.example:store:1", Map.of(FONT, "two", FONT + ".license", SIDECAR))
            )
        );
        assertEquals(Set.of(PACKED, "com.example:store:jar:1/" + FONT), listed(shipped).keySet());
        assertEquals(
            2L, listed(shipped).values().stream().map(component -> component.file().digest()).distinct().count()
        );
    }

    @Test
    void refusesASiblingWhoseNoticesNamePackagesNoSbomIsThereToList() {
        this.publish("", "");
        String notices = "META-INF/licenses/com.example.shop/THIRD-PARTY-NOTICES.txt";
        MavenProject silent = this.product(this.published(Map.of(notices, "  " + PAD + "\n")));
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> this.read(silent));
        assertTrue(
            String.valueOf(refused.getMessage()).contains("com.example:shop:json:cyclonedx:1"), refused::getMessage
        );
        assertEquals(
            List.of(), this.read(this.product(this.published(Map.of(notices, "see pkg:npm/ in the guide\n")))),
            "notices that name no npm package hide none"
        );
    }

    @Test
    void opensNoSiblingThatIsNoJar() {
        this.publish("", "");
        Artifact bundle = this.published(Map.of(FONT, "font", FONT + ".license", SIDECAR));
        bundle.setFile(this.directory.resolve("archives/shop.tgz").toFile());
        assertEquals(List.of(), this.read(this.product(bundle)));
    }

    @Test
    void namesTheLoaderTheSpringBootPluginAddsEvenWhereItsArchiveCannotBeResolved() {
        this.publish(BOOT, "spring-boot-loader", "4.2.1", "Apache-2.0");
        this.publish(BOOT, "spring-boot-jarmode-tools", "4.2.1", "Apache-2.0");
        PluginExecution repackage = new PluginExecution();
        repackage.addGoal("repackage");
        Plugin boot = new Plugin();
        boot.setGroupId(BOOT);
        boot.setArtifactId("spring-boot-maven-plugin");
        boot.setVersion("4.2.1");
        boot.addExecution(repackage);
        MavenProject product = ShippedFixtures.project(ShippedFixtures.module(this.directory), boot);
        product.addLicense(license());
        assertEquals(
            Set.of(
                "org.springframework.boot:spring-boot-loader:jar:4.2.1",
                "org.springframework.boot:spring-boot-jarmode-tools:jar:4.2.1"
            ), listed(this.read(product)).keySet()
        );
    }

    private List<ShippedComponent> read(MavenProject product, MavenProject... reactor) {
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            SystemStreamLog log = new SystemStreamLog();
            return new ShippedInventory(
                new MavenLicenseMetadata(maven.builder(), maven.request()), POLICY, maven.sources(log),
                List.of(reactor), false, log
            ).of(product);
        }
    }

    private static ListedComponent component(Map<String, ListedComponent> listed, String name) {
        return Optional.ofNullable(listed.get(name)).orElseThrow();
    }

    private static Map<String, ListedComponent> listed(List<ShippedComponent> shipped) {
        return shipped.stream().collect(
            Collectors.toMap(
                component -> component.notice().name(),
                component -> ListedComponent.of(
                    component.location().deepCopy().put(GeneratedNotices.NAME, component.notice().name())
                )
            )
        );
    }

    // A module with a node project and a declared font, as the build holds it.
    @SneakyThrows
    private MavenProject sibling() {
        Path root = this.directory.resolve(SHOP);
        Path font = root.resolve("src/main/resources").resolve(FONT);
        Files.createDirectories(font.getParent());
        Files.writeString(font, "font");
        Files.writeString(font.resolveSibling("sample.ttf.license"), SIDECAR);
        FixtureGit.run(root, "init", "--quiet");
        MavenProject sibling = NpmFixture.module(root, true);
        sibling.setFile(root.toRealPath().resolve("pom.xml").toFile());
        return sibling;
    }

    private MavenProject product(Artifact... dependencies) {
        MavenProject product = ShippedFixtures.project(ShippedFixtures.module(this.directory), new Plugin());
        product.addLicense(license());
        product.setArtifacts(Set.of(dependencies));
        return product;
    }

    private static License license() {
        License license = new License();
        license.setName("Ruby");
        return license;
    }

    private Artifact published(Map<String, String> entries) {
        return this.dependency("com.example:shop:1", entries);
    }

    @SneakyThrows
    private Artifact dependency(String coordinate, Map<String, String> entries) {
        Path archives = Files.createDirectories(this.directory.resolve("archives"));
        Map<String, byte[]> written = entries.entrySet().stream().collect(
            Collectors.toMap(Map.Entry::getKey, entry -> ShippedFixtures.text(entry.getValue()))
        );
        String name = coordinate.split(":", -1)[1] + ".jar";
        return ShippedFixtures.artifact(coordinate, ShippedFixtures.archive(archives, name, written));
    }

    private static NoticeComponent notice(Map<String, NoticeComponent> named, String name) {
        return Optional.ofNullable(named.get(name)).orElseThrow();
    }

    // The sibling's POM, under the MIT license, and one more file beside it.
    @SneakyThrows
    private void publish(String suffix, String text) {
        this.publish("com.example", SHOP, RELEASE, MIT);
        if (!suffix.isEmpty()) {
            Files.writeString(
                this.directory.resolve("repository/com/example/shop/1/shop-1" + suffix), text
            );
        }
    }

    @SneakyThrows
    private void publish(String group, String name, String version, String license) {
        Path folder = Files.createDirectories(
            this.directory.resolve("repository").resolve(group.replace('.', '/')).resolve(name).resolve(version)
        );
        Files.writeString(
            folder.resolve(name + '-' + version + ".pom"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>%s</groupId>
                  <artifactId>%s</artifactId>
                  <version>%s</version>
                  <licenses><license><name>%s</name></license></licenses>
                </project>
                """.formatted(group, name, version, license)
        );
    }
}

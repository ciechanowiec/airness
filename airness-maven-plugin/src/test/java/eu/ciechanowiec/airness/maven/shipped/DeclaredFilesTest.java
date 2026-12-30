package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.apache.maven.model.Build;
import org.apache.maven.model.License;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The files a module declares reach its notices: a committed binary by its path, a download by its address, and
 * neither when it is under the project's own license.
 */
class DeclaredFilesTest {

    private static final String VENDOR = "SPDX-FileCopyrightText: 2024 Vendor\nSPDX-License-Identifier: Apache-2.0\n";
    private static final String OWN = "SPDX-FileCopyrightText: 2026 Us\nSPDX-License-Identifier: MIT\n";
    private static final String MODEL = "https://models.example/v1/det.onnx";

    @TempDir
    private Path root;

    @Test
    @SneakyThrows
    void namesACommittedBinaryByItsPathAndADownloadByItsAddress() {
        FixtureGit.run(this.root, "init", "--quiet");
        this.write("src/main/resources/codec.wasm", "wasm");
        this.write("src/main/resources/codec.wasm.license", VENDOR);
        this.write("src/main/resources/own.wasm", "wasm");
        this.write("src/main/resources/own.wasm.license", OWN);
        this.write("src/main/downloads/det.onnx.license", VENDOR);
        this.write("src/main/downloads/own.onnx.license", OWN);
        MavenProject module = module(List.of(MODEL, "https://models.example/v1/own.onnx"));
        assertEquals(
            List.of(
                new NoticeComponent(
                    "src/main/resources/codec.wasm", List.of("Apache-2.0"), "", Map.of("codec.wasm.license", VENDOR)
                ),
                new NoticeComponent(MODEL, List.of("Apache-2.0"), "", Map.of("det.onnx.license", VENDOR))
            ),
            components(module)
        );
    }

    @Test
    void namesADeclaredFileOfAnyKind() {
        FixtureGit.run(this.root, "init", "--quiet");
        this.write("src/main/resources/icon.svg", "<svg/>");
        this.write("src/main/resources/icon.svg.license", VENDOR);
        this.write("src/main/resources/plain.svg", "<svg/>");
        assertEquals(
            List.of("src/main/resources/icon.svg"),
            components(module(List.of())).stream().map(NoticeComponent::name).toList()
        );
    }

    @Test
    @SneakyThrows
    void namesAnEmbeddedComponentByItsDeclarationAndShipsTheDeclarationAsItsNotice() {
        FixtureGit.run(this.root, "init", "--quiet");
        String prawn = "SPDX-FileCopyrightText: 2008 Gregory Brown\nSPDX-License-Identifier: Ruby OR GPL-2.0\n";
        this.write("src/main/embedded/prawn-2.4.0.gem.license", prawn);
        this.write("src/main/embedded/own-1.0.0.gem.license", OWN);
        this.write("src/main/embedded/busboy.npm.license", VENDOR);
        this.write("src/main/embedded/broken-1.0.0.gem.license", "SPDX-License-Identifier: MIT\n");
        assertEquals(
            List.of(
                new NoticeComponent(
                    "prawn-2.4.0.gem", List.of("Ruby", "GPL-2.0"), "", Map.of("prawn-2.4.0.gem.license", prawn)
                )
            ),
            components(module(List.of()))
        );
    }

    private static List<NoticeComponent> components(MavenProject module) {
        return DeclaredFiles.of(module).stream().map(DeclaredFile::component).toList();
    }

    @SneakyThrows
    private void write(String path, String text) {
        Path file = this.root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @SneakyThrows
    private MavenProject module(List<String> urls) {
        Plugin download = new Plugin();
        download.setGroupId("io.github.download-maven-plugin");
        download.setArtifactId("download-maven-plugin");
        urls.forEach(
            url -> {
                Xpp3Dom address = new Xpp3Dom("url");
                address.setValue(url);
                Xpp3Dom configuration = new Xpp3Dom("configuration");
                configuration.addChild(address);
                PluginExecution execution = new PluginExecution();
                execution.addGoal("wget");
                execution.setConfiguration(configuration);
                download.addExecution(execution);
            }
        );
        Build build = new Build();
        build.addPlugin(download);
        License license = new License();
        license.setName("MIT");
        Model model = new Model();
        model.setBuild(build);
        model.addLicense(license);
        MavenProject module = new MavenProject(model);
        // Git names the working tree by its real path, which a temporary directory on macOS reaches through a link.
        module.setFile(this.root.toRealPath().resolve("pom.xml").toFile());
        return module;
    }
}

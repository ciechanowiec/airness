package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A Ruby gem a shipped archive embeds without a license file of its own, or a default gem of the runtime whose gemspec
 * states no license, needs a declaration in the module, a gem with one or a default gem that states its license needs
 * none, and a declaration no such gem needs is stale.
 */
class EmbeddedGemsTest {

    private static final String PDF = "org.asciidoctor:asciidoctorj-pdf:jar:2.3.23";
    private static final String STDLIB = "org.jruby:jruby-stdlib:jar:9.4.14.0";
    private static final String HOME = "META-INF/jruby.home/lib/ruby/gems/shared/";
    private static final String PRAWN = "prawn-2.4.0";
    private static final String CODE = "# code\n";
    private static final String GEMSPEC = ".gemspec";
    // RubyGems separates the require paths in a gemspec's stub comment with a NUL character.
    private static final String CGI_GEMSPEC = """
        # stub: cgi 0.3.7 java lib\0ext/java/lib
          s.licenses = ["Ruby".freeze, "BSD-2-Clause".freeze]
        """;
    private static final String CGI = "cgi-0.3.7-java";
    private static final String FIXPOSIX = "ffi-bindings-libfixposix-0.5.1.0";
    private static final String IO_WAIT = "io-wait-0.3.0-java";

    @TempDir
    private Path directory;

    @Test
    void asksForADeclarationOfAGemWithoutALicenseFileOfItsOwn() {
        Path pdf = this.archive(
            "pdf.jar", Map.of(
                "specifications/" + PRAWN + GEMSPEC,
                "Gem::Specification.new do |s|\n  s.licenses = [\"PRAWN\".freeze, \"GPL-2.0\".freeze]\nend\n",
                "gems/" + PRAWN + "/lib/prawn.rb", CODE,
                "gems/" + PRAWN + "/data/fonts/LICENSE", "a font's license, not the gem's",
                "specifications/rouge-3.30.0.gemspec", "Gem::Specification.new do |g|\n  g.license = 'MIT'\nend\n",
                "gems/rouge-3.30.0/lib/rouge.rb", CODE,
                "specifications/afm-0.2.2.gemspec", "Gem::Specification.new do |s|\nend\n",
                "gems/afm-0.2.2/lib/afm.rb", CODE
            )
        );
        assertEquals(
            List.of(
                "afm-0.2.2 in " + PDF + ", whose gemspec declares no license",
                PRAWN + " in " + PDF + ", whose gemspec declares PRAWN, GPL-2.0",
                "rouge-3.30.0 in " + PDF + ", whose gemspec declares MIT"
            ),
            missing(EmbeddedGems.findings(Map.of(PDF, pdf), List.of(), entries(pdf)))
        );
        assertEquals(
            List.of("rouge-3.30.0 in " + PDF + ", whose gemspec declares MIT"),
            missing(EmbeddedGems.findings(Map.of(PDF, pdf), List.of(PRAWN, "afm-0.2.2"), entries(pdf))),
            "a declared gem needs nothing more"
        );
    }

    @Test
    void needsNothingForAGemWithALicenseFileADefaultGemOrASpecificationWithoutFiles() {
        Path stdlib = this.archive(
            "stdlib.jar", Map.of(
                HOME + "specifications/rake-13.0.6.gemspec", "s.licenses = [\"MIT\".freeze]\n",
                HOME + "gems/rake-13.0.6/MIT-LICENSE", "MIT",
                HOME + "gems/rake-13.0.6/lib/rake.rb", CODE,
                HOME + "specifications/net-ftp-0.3.7.gemspec", "s.licenses = [\"Ruby\", \"BSD-2-Clause\"]\n",
                HOME + "gems/net-ftp-0.3.7/COPYING", "Ruby",
                HOME + "specifications/default/json-2.7.1-java.gemspec", "s.licenses = [\"Ruby\"]\n",
                HOME + "gems/json-2.7.1-java/lib/json.rb", CODE,
                HOME + "specifications/ghost-1.0.0.gemspec", "s.licenses = [\"MIT\"]\n"
            )
        );
        assertEquals(List.of(), missing(EmbeddedGems.findings(Map.of(STDLIB, stdlib), List.of(), entries(stdlib))));
    }

    @Test
    void asksForADeclarationOfADefaultGemWhoseGemspecStatesNoLicense() {
        Path stdlib = this.archive(
            "stdlib.jar", Map.of(
                HOME + "specifications/default/" + CGI + GEMSPEC,
                CGI_GEMSPEC,
                HOME + "specifications/default/" + FIXPOSIX + GEMSPEC,
                "# stub: ffi-bindings-libfixposix 0.5.1.0 ruby lib\n  s.name = \"ffi-bindings-libfixposix\".freeze\n",
                HOME + "specifications/default/" + IO_WAIT + GEMSPEC,
                "# stub: io-wait 0.3.0 java lib\0ext/java/lib\n"
            )
        );
        String undeclared = " in " + STDLIB + ", a default gem whose gemspec states no license";
        assertEquals(
            List.of(FIXPOSIX + undeclared, IO_WAIT + undeclared),
            missing(EmbeddedGems.findings(Map.of(STDLIB, stdlib), List.of(), entries(stdlib))),
            "a NUL that separates the stub's require paths still lets the gemspec's licenses be read"
        );
        List<Findings> declared = EmbeddedGems.findings(
            Map.of(STDLIB, stdlib), List.of(FIXPOSIX, IO_WAIT, CGI), entries(stdlib)
        );
        assertEquals(List.of(), missing(declared));
        assertEquals(
            List.of("src/main/embedded/" + CGI + ".gem.license"), declared.getLast().offences(),
            "a default gem that states its license needs no declaration"
        );
    }

    @Test
    void reportsADeclarationThatNoShippedGemRequires() {
        Path stdlib = this.archive(
            "licensed.jar", Map.of(
                HOME + "specifications/rake-13.0.6.gemspec", "s.licenses = [\"MIT\"]\n",
                HOME + "gems/rake-13.0.6/MIT-LICENSE", "MIT"
            )
        );
        List<Findings> findings = EmbeddedGems.findings(
            Map.of(STDLIB, stdlib), List.of("rake-13.0.6", PRAWN), entries(stdlib)
        );
        assertEquals(List.of(), missing(findings));
        assertEquals(
            List.of("src/main/embedded/prawn-2.4.0.gem.license", "src/main/embedded/rake-13.0.6.gem.license"),
            findings.getLast().offences()
        );
    }

    @Test
    void countsOnlyAGemTheFinishedArchiveShipsOrNestsWhole() {
        Path pdf = this.archive(
            "asciidoctorj-pdf-2.3.23.jar", Map.of(
                "specifications/" + PRAWN + GEMSPEC, "s.licenses = [\"PRAWN\"]\n",
                "gems/" + PRAWN + "/lib/p.rb", CODE,
                "specifications/haml-5.2.2.gemspec", "s.licenses = [\"MIT\"]\n",
                "gems/haml-5.2.2/lib/haml.rb", CODE
            )
        );
        List<Findings> filtered = EmbeddedGems.findings(
            Map.of(PDF, pdf), List.of(PRAWN, "haml-5.2.2"),
            Set.of("specifications/" + PRAWN + GEMSPEC, "gems/" + PRAWN + "/lib/p.rb")
        );
        assertEquals(List.of(), missing(filtered), "a gem the packaging leaves out needs no declaration");
        assertEquals(List.of("src/main/embedded/haml-5.2.2.gem.license"), filtered.getLast().offences());
        assertEquals(
            List.of("haml-5.2.2 in " + PDF + ", whose gemspec declares MIT"),
            missing(EmbeddedGems.findings(Map.of(PDF, pdf), List.of(PRAWN), Set.of("lib/asciidoctorj-pdf-2.3.23.jar"))),
            "an archive nested whole ships every gem it embeds"
        );
    }

    @Test
    @SneakyThrows
    void readsTheDeclarationsOfARepackagingModuleAndLeavesALibraryAlone() {
        Path root = this.directory.resolve("module");
        Files.createDirectories(root.resolve("src/main/embedded"));
        FixtureGit.run(root, "init", "--quiet");
        Files.writeString(
            root.resolve("src/main/embedded/" + PRAWN + ".gem.license"),
            "SPDX-FileCopyrightText: 2008 Gregory Brown\nSPDX-License-Identifier: Ruby\n"
        );
        Path pdf = this.archive(
            "asciidoctorj-pdf-2.3.23.jar", Map.of(
                "specifications/" + PRAWN + GEMSPEC, "s.licenses = [\"PRAWN\"]\n",
                "gems/" + PRAWN + "/lib/p.rb", CODE,
                "specifications/ttfunk-1.7.0.gemspec", "s.licenses = [\"Nonstandard\"]\n",
                "gems/ttfunk-1.7.0/lib/ttfunk.rb", CODE
            )
        );
        Artifact artifact = new DefaultArtifact(
            "org.asciidoctor", "asciidoctorj-pdf", "2.3.23", "runtime", "jar", "", new DefaultArtifactHandler("jar")
        );
        artifact.setFile(pdf.toFile());
        Plugin shade = new Plugin();
        shade.setGroupId("org.apache.maven.plugins");
        shade.setArtifactId("maven-shade-plugin");
        MavenProject repackaging = module(root, shade);
        repackaging.setArtifacts(Set.of(artifact));
        List<Findings> findings = EmbeddedGems.findings(repackaging, List.of(pdf));
        assertEquals(List.of("ttfunk-1.7.0 in " + PDF + ", whose gemspec declares Nonstandard"), missing(findings));
        assertEquals(List.of(), findings.getLast().offences());
        Path tests = this.archive("product-tests.jar", Map.of("com/example/ProductTest.class", CODE));
        assertEquals(
            List.of(), EmbeddedGems.findings(repackaging, List.of(pdf, tests)).getLast().offences(),
            "a declaration one archive needs is needed, whatever else the module attaches"
        );
        MavenProject library = module(root, new Plugin());
        library.setArtifacts(Set.of(artifact));
        assertEquals(List.of(), EmbeddedGems.findings(library, List.of(pdf)), "a library embeds nothing");
    }

    @SneakyThrows
    private static Set<String> entries(Path archive) {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            return zip.stream().map(ZipEntry::getName).collect(Collectors.toUnmodifiableSet());
        }
    }

    private static List<String> missing(List<Findings> findings) {
        return findings.getFirst().offences();
    }

    @SneakyThrows
    private static MavenProject module(Path root, Plugin plugin) {
        Build build = new Build();
        build.addPlugin(plugin);
        Model model = new Model();
        model.setGroupId("com.example");
        model.setArtifactId("product");
        model.setPackaging("jar");
        model.setBuild(build);
        MavenProject module = new MavenProject(model);
        // Git names the working tree by its real path, which a temporary directory on macOS reaches through a link.
        module.setFile(root.toRealPath().resolve("pom.xml").toFile());
        return module;
    }

    @SneakyThrows
    private Path archive(String name, Map<String, String> entries) {
        Path archive = this.directory.resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                write(zip, entry);
            }
        }
        return archive;
    }

    @SneakyThrows
    private static void write(ZipOutputStream zip, Map.Entry<String, String> entry) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}

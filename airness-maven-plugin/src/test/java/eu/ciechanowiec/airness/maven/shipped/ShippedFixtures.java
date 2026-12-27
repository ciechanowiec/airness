package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.maven.FixtureGit;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.jspecify.annotations.Nullable;

/**
 * A module that shades JRuby and AsciidoctorJ PDF, the dependency archives it ships, and the SBOM the CycloneDX Maven
 * plugin wrote for it.
 */
@UtilityClass
public final class ShippedFixtures {

    public static final String SNAKEYAML = "pkg:maven/org.snakeyaml/snakeyaml-engine@2.9?type=jar";
    public static final String HOME = "META-INF/jruby.home/lib/ruby/";

    // The layout the CycloneDX Maven plugin writes: Jackson's pretty printer with every array broken into lines.
    public static final String BOM = """
        {
          "bomFormat" : "CycloneDX",
          "specVersion" : "1.6",
          "version" : 1,
          "metadata" : {
            "component" : {
              "type" : "library",
              "bom-ref" : "pkg:maven/com.example/product@1.0.0?type=jar",
              "group" : "com.example",
              "name" : "product",
              "version" : "1.0.0",
              "purl" : "pkg:maven/com.example/product@1.0.0?type=jar"
            }
          },
          "components" : [
            {
              "type" : "library",
              "bom-ref" : "pkg:maven/org.jruby/jruby-stdlib@9.4.14.0?type=jar",
              "group" : "org.jruby",
              "name" : "jruby-stdlib",
              "version" : "9.4.14.0",
              "scope" : "required",
              "purl" : "pkg:maven/org.jruby/jruby-stdlib@9.4.14.0?type=jar"
            },
            {
              "type" : "library",
              "bom-ref" : "pkg:maven/org.asciidoctor/asciidoctorj-pdf@2.3.23?type=jar",
              "group" : "org.asciidoctor",
              "name" : "asciidoctorj-pdf",
              "version" : "2.3.23",
              "scope" : "required",
              "purl" : "pkg:maven/org.asciidoctor/asciidoctorj-pdf@2.3.23?type=jar"
            },
            {
              "type" : "library",
              "bom-ref" : "pkg:maven/com.github.jnr/jffi@1.3.13?type=jar",
              "group" : "com.github.jnr",
              "name" : "jffi",
              "version" : "1.3.13",
              "scope" : "required",
              "purl" : "pkg:maven/com.github.jnr/jffi@1.3.13?type=jar"
            },
            {
              "type" : "library",
              "bom-ref" : "pkg:maven/com.github.jnr/jffi@1.3.13?classifier=native&type=jar",
              "group" : "com.github.jnr",
              "name" : "jffi",
              "version" : "1.3.13",
              "scope" : "required",
              "purl" : "pkg:maven/com.github.jnr/jffi@1.3.13?classifier=native&type=jar"
            },
            {
              "type" : "library",
              "bom-ref" : "pkg:maven/dk.dren/hunspell@2.2.0?type=jar",
              "group" : "dk.dren",
              "name" : "hunspell",
              "version" : "2.2.0",
              "purl" : "pkg:maven/dk.dren/hunspell@2.2.0?type=jar"
            },
            {
              "type" : "library",
              "bom-ref" : "pkg:maven/org.bouncycastle/bcprov-jdk18on@1.79?type=jar",
              "group" : "org.bouncycastle",
              "name" : "bcprov-jdk18on",
              "version" : "1.79",
              "scope" : "required",
              "purl" : "pkg:maven/org.bouncycastle/bcprov-jdk18on@1.79?type=jar"
            }
          ],
          "dependencies" : [
            {
              "ref" : "pkg:maven/com.example/product@1.0.0?type=jar",
              "dependsOn" : [
                "pkg:maven/org.jruby/jruby-stdlib@9.4.14.0?type=jar",
                "pkg:maven/org.asciidoctor/asciidoctorj-pdf@2.3.23?type=jar",
                "pkg:maven/com.github.jnr/jffi@1.3.13?type=jar",
                "pkg:maven/com.github.jnr/jffi@1.3.13?classifier=native&type=jar",
                "pkg:maven/dk.dren/hunspell@2.2.0?type=jar",
                "pkg:maven/org.bouncycastle/bcprov-jdk18on@1.79?type=jar"
              ]
            },
            {
              "ref" : "pkg:maven/org.jruby/jruby-stdlib@9.4.14.0?type=jar",
              "dependsOn" : [ ]
            },
            {
              "ref" : "pkg:maven/com.github.jnr/jffi@1.3.13?type=jar",
              "dependsOn" : [ ]
            },
            {
              "ref" : "pkg:maven/com.github.jnr/jffi@1.3.13?classifier=native&type=jar",
              "dependsOn" : [ ]
            },
            {
              "ref" : "pkg:maven/dk.dren/hunspell@2.2.0?type=jar",
              "dependsOn" : [ ]
            },
            {
              "ref" : "pkg:maven/org.bouncycastle/bcprov-jdk18on@1.79?type=jar",
              "dependsOn" : [ ]
            }
          ]
        }""".replace("\n", System.lineSeparator());

    static final String PRODUCT = "pkg:maven/com.example/product@1.0.0?type=jar";
    static final String STDLIB = "pkg:maven/org.jruby/jruby-stdlib@9.4.14.0?type=jar";
    static final String PDF = "pkg:maven/org.asciidoctor/asciidoctorj-pdf@2.3.23?type=jar";
    static final String JFFI = "pkg:maven/com.github.jnr/jffi@1.3.13?type=jar";
    static final String JFFI_NATIVE = "pkg:maven/com.github.jnr/jffi@1.3.13?classifier=native&type=jar";
    static final String HUNSPELL = "pkg:maven/dk.dren/hunspell@2.2.0?type=jar";
    static final String BCPROV = "pkg:maven/org.bouncycastle/bcprov-jdk18on@1.79?type=jar";
    static final String BOUNCY = HOME + "stdlib/org/bouncycastle/bcprov-jdk18on/1.79/bcprov-jdk18on-1.79.jar";

    private static final String GEMS = HOME + "gems/shared/";
    private static final String SNAKE = HOME + "stdlib/org/snakeyaml/snakeyaml-engine/2.9/snakeyaml-engine-2.9.jar";
    private static final String PRAWN = "specifications/prawn-2.4.0.gemspec";
    private static final String AFM = "specifications/afm-0.2.2.gemspec";
    private static final String UNVERSIONED = "specifications/unversioned.gemspec";
    private static final String JAR = "jar";

    /**
     * Writes the module, its dependency archives, its finished archive and its SBOM.
     *
     * @param directory where they are written
     * @return the module with its dependencies resolved, its finished archive and its SBOM
     */
    @SneakyThrows
    public static ShippedScenario scenario(Path directory) {
        Path jffi = archive(directory, "jffi.jar", Map.of("com/kenai/jffi/Foreign.class", text("class")));
        Path finished = archive(
            directory, "product.jar", Map.of(
                "lib/", text(""), "lib/stdlib.jar", text("whole"), PRAWN, text(""), AFM, text(""),
                UNVERSIONED, text("")
            )
        );
        MavenProject module = repackaging(module(directory));
        module.getBuild().setDirectory(directory.toString());
        module.setArtifacts(
            Set.of(
                artifact("org.jruby:jruby-stdlib:9.4.14.0", stdlib(directory)),
                artifact("org.asciidoctor:asciidoctorj-pdf:2.3.23", pdf(directory)),
                artifact("com.github.jnr:jffi:1.3.13", jffi), artifact("com.github.jnr:jffi:1.3.13:native", jffi),
                artifact("dk.dren:hunspell:2.2.0", jffi)
            )
        );
        return new ShippedScenario(() -> module, finished, Files.writeString(directory.resolve("bom.json"), BOM));
    }

    // JRuby's library, which the finished archive nests whole: a default gem, a gem, and nested archives.
    private static Path stdlib(Path directory) {
        return archive(
            directory, "stdlib.jar", Map.of(
                GEMS + "specifications/default/json-2.7.1-java.gemspec", text(
                    """
                        s.name = "json".freeze
                        s.version = "2.7.1"
                        s.platform = "java".freeze
                        s.licenses = ["Ruby"]
                        """
                ),
                GEMS + "specifications/rake-13.0.6.gemspec", text(
                    """
                        s.name = "rake".freeze
                        s.version = Gem::Version.new("13.0.6")
                        s.platform = "ruby"
                        s.licenses = ["MIT".freeze]
                        """
                ),
                GEMS + "gems/rake-13.0.6/MIT-LICENSE", text("MIT"),
                BOUNCY, nested(Map.of("org/bouncycastle/Provider.class", text("class"))),
                SNAKE, nested(
                    Map.of(
                        "META-INF/maven/org.snakeyaml/snakeyaml-engine/pom.properties",
                        text("groupId=org.snakeyaml\nartifactId=snakeyaml-engine\nversion=2.9\n")
                    )
                ),
                HOME + "stdlib/jopenssl.jar", nested(Map.of("Jopenssl.class", text("class")))
            )
        );
    }

    // AsciidoctorJ PDF, whose gems the finished archive holds as entries, haml filtered out.
    private static Path pdf(Path directory) {
        return archive(
            directory, "asciidoctorj-pdf-2.3.23.jar", Map.of(
                PRAWN, text(
                    """
                        s.name = %q{prawn}
                        s.version = "2.4.0".freeze
                        s.licenses = ["PRAWN", "GPL-2.0"]
                        """
                ),
                AFM, text("Gem::Specification.new do |s|\nend\n"),
                "specifications/haml-5.2.2.gemspec", text("s.name = \"haml\"\ns.version = \"5.2.2\"\n"),
                UNVERSIONED, text("s.licenses = [\"MIT\"]\n")
            )
        );
    }

    /**
     * A dependency by its coordinate.
     *
     * @param coordinate groupId:artifactId:version and an optional classifier
     * @param file       its archive, if it has one
     * @return the dependency
     */
    public static Artifact artifact(String coordinate, @Nullable Path file) {
        String[] parts = coordinate.split(":", -1);
        Artifact artifact = new DefaultArtifact(
            parts[0], parts[1], parts[2], "runtime", JAR, parts.length > 3 ? parts[3] : "",
            new DefaultArtifactHandler(JAR)
        );
        Optional.ofNullable(file).map(Path::toFile).ifPresent(artifact::setFile);
        return artifact;
    }

    /**
     * A Git working tree holding a module that declares prawn's license.
     *
     * @param directory where it is made
     * @return the module's base directory
     */
    @SneakyThrows
    static Path module(Path directory) {
        Path root = directory.resolve("module");
        Files.createDirectories(root.resolve("src/main/embedded"));
        FixtureGit.run(root, "init", "--quiet");
        Files.writeString(
            root.resolve("src/main/embedded/prawn-2.4.0.gem.license"),
            "SPDX-FileCopyrightText: 2008 Gregory Brown\nSPDX-License-Identifier: Ruby\n"
        );
        return root;
    }

    // A module whose shade leaves out Hunspell and the native JFFI archive.
    private static MavenProject repackaging(Path root) {
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        Xpp3Dom set = new Xpp3Dom("artifactSet");
        Xpp3Dom list = new Xpp3Dom("excludes");
        Stream.of("dk.dren:hunspell", "com.github.jnr:jffi:native").map(
            pattern -> {
                Xpp3Dom exclude = new Xpp3Dom("exclude");
                exclude.setValue(pattern);
                return exclude;
            }
        ).forEach(list::addChild);
        set.addChild(list);
        configuration.addChild(set);
        Plugin shade = new Plugin();
        shade.setGroupId("org.apache.maven.plugins");
        shade.setArtifactId("maven-shade-plugin");
        shade.setConfiguration(configuration);
        return project(root, shade);
    }

    /**
     * A module that declares one build plugin.
     *
     * @param root   the module's base directory
     * @param plugin the plugin
     * @return the module
     */
    @SneakyThrows
    static MavenProject project(Path root, Plugin plugin) {
        Build build = new Build();
        build.addPlugin(plugin);
        build.setDirectory(root.resolve("target").toString());
        Model model = new Model();
        model.setGroupId("com.example");
        model.setArtifactId("product");
        model.setVersion("1.0.0");
        model.setPackaging(JAR);
        model.setBuild(build);
        MavenProject module = new MavenProject(model);
        // Git names the working tree by its real path, which a temporary directory on macOS reaches through a link.
        module.setFile(root.toRealPath().resolve("pom.xml").toFile());
        return module;
    }

    /**
     * Publishes the POM of snakeyaml-engine 2.9, which JRuby nests in its library, under one license, to the local
     * repository a {@link ReportMavenFixture} of the same directory reads.
     *
     * @param directory the directory the fixture is made in
     * @param license   the name of the license the POM declares
     */
    @SneakyThrows
    public static void publishSnakeyaml(Path directory, String license) {
        String[] parts = "org.snakeyaml:snakeyaml-engine:2.9".split(":", -1);
        Path folder = Files.createDirectories(
            directory.resolve("repository").resolve(parts[0].replace('.', '/')).resolve(parts[1]).resolve(parts[2])
        );
        Files.writeString(
            folder.resolve(parts[1] + '-' + parts[2] + ".pom"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>%s</groupId><artifactId>%s</artifactId>
                <version>%s</version><licenses><license><name>%s</name></license></licenses></project>
                """.formatted(parts[0], parts[1], parts[2], license)
        );
    }

    static byte[] text(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @SneakyThrows
    static byte[] nested(Map<String, byte[]> entries) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            write(zip, entries);
        }
        return bytes.toByteArray();
    }

    /**
     * Writes an archive whose entries are sorted by name, a name ending in a slash being a directory.
     *
     * @param directory where it is written
     * @param name      its file name
     * @param entries   its entries
     * @return the archive
     */
    @SneakyThrows
    static Path archive(Path directory, String name, Map<String, byte[]> entries) {
        Path archive = directory.resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            write(zip, entries);
        }
        return archive;
    }

    private static void write(ZipOutputStream zip, Map<String, byte[]> entries) {
        new TreeMap<>(entries).forEach((name, bytes) -> write(zip, name, bytes));
    }

    @SneakyThrows
    private static void write(ZipOutputStream zip, String name, byte[] bytes) {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
}

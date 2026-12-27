package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a dependency archive carries is read from the gemspecs and the nested Maven archives the finished archive
 * ships, and a nested archive is placed in its group only by what proves the group.
 */
class EmbeddedComponentsTest {

    private static final String CLASS = "class";
    // RubyGems separates the require paths in a gemspec's stub comment with a NUL character.
    private static final String CGI_GEMSPEC = """
        # stub: cgi 0.3.7 java lib\0ext/java/lib
          s.licenses = ["Ruby".freeze, "BSD-2-Clause".freeze]
        """;
    private static final String RAKE_SPECIFICATION = "specifications/rake-13.0.6.gemspec";
    private static final String RAKE_LICENSE = "gems/rake-13.0.6/MIT-LICENSE";
    private static final String MIT_TEXT = "MIT text";

    @TempDir
    private Path directory;

    @Test
    void placesANestedArchiveOnlyByWhatProvesItsGroup() {
        Path stdlib = ShippedFixtures.archive(
            this.directory, "alone.jar", Map.of(
                ShippedFixtures.BOUNCY, ShippedFixtures.nested(
                    Map.of("org/bouncycastle/Provider.class", ShippedFixtures.text(CLASS))
                ),
                ShippedFixtures.HOME + "stdlib/jline/jline/2.14.6/jline-2.14.6.jar", ShippedFixtures.nested(
                    Map.of(
                        "META-INF/maven/a/other/pom.properties", ShippedFixtures.text("groupId=a\n"),
                        "META-INF/maven/jline/jline/pom.properties", ShippedFixtures.text("groupId= \nversion=2.14.6\n")
                    )
                ),
                ShippedFixtures.HOME + "stdlib/", ShippedFixtures.text(""),
                ShippedFixtures.HOME + "stdlib/z/1.0/z-1.0.jar", ShippedFixtures.nested(
                    Map.of("Z.class", ShippedFixtures.text(CLASS))
                ),
                "META-INF/other/x/z/1.0/z-1.0.jar", ShippedFixtures.nested(
                    Map.of("META-INF/maven/a.b/z/pom.properties", ShippedFixtures.text("version=1.0\n"))
                )
            )
        );
        assertEquals(
            List.of("pkg:maven/jline/jline@2.14.6?type=jar", ShippedFixtures.BCPROV), references(
                read("lib/alone.jar", stdlib)
            ),
            "the directory names the group when pom.properties names none, a group that does not end the path"
                + " proves nothing and no proven prefix holds it with a directory to spare, and the Bouncy Castle"
                + " archive takes the prefix jline proved"
        );
        Path lonely = ShippedFixtures.archive(
            this.directory, "lonely.jar", Map.of(
                ShippedFixtures.BOUNCY, ShippedFixtures.nested(Map.of("A.class", ShippedFixtures.text(CLASS)))
            )
        );
        assertEquals(List.of(), read("lonely.jar", lonely), "an archive no Maven metadata places is not guessed");
        assertEquals(
            List.of(), read("notes.txt", this.directory.resolve("notes.txt")),
            "a dependency that is no archive carries nothing"
        );
    }

    @Test
    void readsAGemFromItsGemspecOrItsFileName() {
        Path gems = ShippedFixtures.archive(
            this.directory, "gems.jar", Map.of(
                "specifications/named.gemspec", ShippedFixtures.text("s.name = \"named\"\n"),
                "specifications/blank-1.0.gemspec", ShippedFixtures.text("s.name = \"\"\n"),
                "specifications/rake-13.0.6.gemspec", ShippedFixtures.text("s.licenses = [\"MIT\"]\n")
            )
        );
        List<EmbeddedComponents.Embedded> found = new ContributedEntries(Set.of("lib/gems.jar")).read(
            gems, contribution -> EmbeddedComponents.read(contribution, Map.of("rake-13.0.6", " "))
        );
        assertEquals(
            List.of("pkg:gem/blank@1.0", "pkg:gem/rake@13.0.6"), references(found),
            "an empty name falls back to the file name, and a gem without a version is left out"
        );
        assertEquals(
            List.of(List.of(), List.of("MIT")), found.stream().map(EmbeddedComponents.Embedded::licenses).toList(),
            "a declaration without a license leaves the gemspec's licenses"
        );
    }

    @Test
    void readsTheLegalFilesAGemOrANestedArchiveCarries() {
        Path stdlib = ShippedFixtures.archive(
            this.directory, "legal.jar", Map.of(
                "specifications/default/cgi-0.3.7-java.gemspec", ShippedFixtures.text(CGI_GEMSPEC),
                RAKE_SPECIFICATION, ShippedFixtures.text("s.name = \"rake\"\ns.version = \"13.0.6\"\n"),
                RAKE_LICENSE, ShippedFixtures.text(MIT_TEXT),
                "gems/rake-13.0.6/lib/rake.rb", ShippedFixtures.text("# code\n"),
                "gems/rake-13.0.6/doc/LICENSE", ShippedFixtures.text("what the gem bundles"),
                ShippedFixtures.HOME + "stdlib/org/snakeyaml/snakeyaml-engine/2.9/snakeyaml-engine-2.9.jar",
                ShippedFixtures.nested(
                    Map.of(
                        "META-INF/maven/org.snakeyaml/snakeyaml-engine/pom.properties",
                        ShippedFixtures.text("groupId=org.snakeyaml\n"), "META-INF/LICENSE.txt",
                        ShippedFixtures.text("Apache text"), "org/Yaml.class", ShippedFixtures.text(CLASS)
                    )
                )
            )
        );
        Map<String, EmbeddedComponents.Embedded> found = read("lib/legal.jar", stdlib).stream()
            .collect(Collectors.toMap(EmbeddedComponents.Embedded::reference, component -> component));
        EmbeddedComponents.Embedded cgi = component(found, "pkg:gem/cgi@0.3.7?platform=java");
        assertEquals(List.of("Ruby", "BSD-2-Clause"), cgi.licenses(), "a NUL in the stub is no binary content");
        assertEquals(Map.of(), cgi.notices(), "a default gem has no directory of its own");
        assertEquals(
            Map.of(RAKE_LICENSE, MIT_TEXT), component(found, "pkg:gem/rake@13.0.6").notices(),
            "a legal file deeper in the gem belongs to what the gem bundles"
        );
        assertEquals(
            Map.of("META-INF/LICENSE.txt", "Apache text"), component(found, ShippedFixtures.SNAKEYAML).notices()
        );
        List<EmbeddedComponents.Embedded> filtered = new ContributedEntries(Set.of(RAKE_SPECIFICATION)).read(
            stdlib, contribution -> EmbeddedComponents.read(contribution, Map.of())
        );
        assertEquals(
            List.of(Map.of()), filtered.stream().map(EmbeddedComponents.Embedded::notices).toList(),
            "a legal file the finished archive leaves out is not the gem's in the product"
        );
    }

    private static EmbeddedComponents.Embedded component(
        Map<String, EmbeddedComponents.Embedded> found, String reference
    ) {
        return Optional.ofNullable(found.get(reference)).orElseThrow();
    }

    private static List<EmbeddedComponents.Embedded> read(String shipped, Path archive) {
        return new ContributedEntries(Set.of(shipped)).read(
            archive, contribution -> EmbeddedComponents.read(contribution, Map.of())
        );
    }

    private static List<String> references(List<EmbeddedComponents.Embedded> found) {
        return found.stream().map(EmbeddedComponents.Embedded::reference).sorted().toList();
    }
}

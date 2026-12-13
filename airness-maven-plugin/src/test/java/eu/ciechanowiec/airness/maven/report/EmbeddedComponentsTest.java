package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a dependency archive carries is read from the gemspecs and the nested Maven archives the finished archive
 * ships, and a nested archive is placed in its group only by what proves the group.
 */
class EmbeddedComponentsTest {

    private static final String CLASS = "class";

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

    private static List<EmbeddedComponents.Embedded> read(String shipped, Path archive) {
        return new ContributedEntries(Set.of(shipped)).read(
            archive, contribution -> EmbeddedComponents.read(contribution, Map.of())
        );
    }

    private static List<String> references(List<EmbeddedComponents.Embedded> found) {
        return found.stream().map(EmbeddedComponents.Embedded::reference).sorted().toList();
    }
}

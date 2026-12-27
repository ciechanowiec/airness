package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * A skill someone else wrote ships with its license and says where it comes from, wherever Airness hands it out: among
 * the managed files or in a starter.
 *
 * <p>A skill is taken for someone else's unless it is listed here as Airness's own, so a new one is either declared the
 * harness's work or brings its license.
 */
class SelfSkillLicensesTest {

    private static final Set<String> OWN = Set.of("guideline-review", "scout");
    private static final Set<String> GENERATED = Set.of("target", "node_modules");
    private static final String MANIFEST = "SKILL.md.";

    @Test
    void shipsTheLicenseOfEverySkillThatIsNotItsOwn() {
        List<Path> foreign = manifests().stream().filter(manifest -> !OWN.contains(name(manifest))).toList();
        assertFalse(foreign.isEmpty(), "the shipped skills were not found");
        assertEquals(
            List.of(), foreign.stream().filter(manifest -> !licensed(manifest)).map(Path::toString).toList(),
            "a copied skill keeps its LICENSE.txt, with a license line that names its terms and its source"
        );
    }

    @SneakyThrows
    private static boolean licensed(Path manifest) {
        String suffix = String.valueOf(manifest.getFileName()).substring(MANIFEST.length());
        Path license = manifest.resolveSibling("LICENSE.txt." + suffix);
        return Files.isRegularFile(license) && Files.readString(license).contains("Copyright")
            && Files.readAllLines(manifest).stream().filter(line -> line.startsWith("license: "))
                .anyMatch(line -> line.contains("LICENSE.txt") && line.contains("Adapted by Airness from"));
    }

    private static String name(Path manifest) {
        return String.valueOf(manifest.getName(manifest.getNameCount() - 2));
    }

    // A module's own files, whatever stack it belongs to, less what a build wrote.
    private static List<Path> manifests() {
        return SelfModules.directories().stream().flatMap(SelfSkillLicensesTest::manifests).toList();
    }

    @SneakyThrows
    private static Stream<Path> manifests(Path root) {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(file -> String.valueOf(file.getFileName()).startsWith(MANIFEST))
                .filter(file -> !GENERATED.contains(String.valueOf(root.relativize(file).getName(0)))).toList()
                .stream();
        }
    }
}

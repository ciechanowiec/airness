package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.content.TypographyRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The design skill every repository with a node project receives contradicts no check of the harness.
 *
 * <p>The skill is the work of another publisher, and its original allows what the harness fails: longer lines for
 * serif text, justified text, and typography the repository scan bans. A later copy of the original would bring
 * each of them back, and an agent that follows it would then write what the build refuses.
 */
class SelfDesignSkillTest {

    private static final Path SKILL = Path.of(
        "airness-assets/src/main/resources/airness/files/node/.agents/skills/frontend-design/SKILL.md.asset"
    );
    private static final Path LICENSE = SKILL.resolveSibling("LICENSE.txt.asset");

    @Test
    void holdsEveryTypefaceToTheLineLengthTheBrowserSweepAllows() {
        String skill = read(SKILL);
        assertAll(
            () -> assertTrue(skill.contains("line lengths of less than 80 characters"), "the limit is stated"),
            () -> assertTrue(skill.contains("This holds for serif typefaces too"), "no typeface is excepted from it")
        );
    }

    @Test
    void offersNoJustifiedText() {
        List<String> offers = read(SKILL).lines()
            .filter(line -> line.contains("justified"))
            .filter(line -> !line.startsWith("license:"))
            .filter(line -> !line.contains("aesthetic risk if justified"))
            .toList();
        assertEquals(List.of(), offers, "the browser sweep fails justified text");
    }

    @Test
    void holdsNoTypographyTheRepositoryScanBans() {
        assertEquals(List.of(), TypographyRules.findViolations(read(SKILL)));
    }

    @Test
    void namesItsSourceAndItsChangesBesideTheLicenseItRequires() {
        String license = read(SKILL).lines().filter(line -> line.startsWith("license:")).findFirst().orElse("");
        assertAll(
            () -> assertTrue(license.contains("Adapted by Airness from the frontend-design skill"), license),
            () -> assertTrue(license.contains("Changed are"), license),
            () -> assertFalse(read(LICENSE).isBlank(), "the license text travels with the skill")
        );
    }

    @SneakyThrows
    private static String read(Path file) {
        return Files.readString(SelfModules.repository().resolve(file));
    }
}

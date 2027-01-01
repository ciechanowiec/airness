package eu.ciechanowiec.airness.governance.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies that no plugin is enabled beside a skill of the same name.
 */
class SkillPluginCheckTest {

    @Test
    void namesAnEnabledPluginAndTheSkillOfTheSameName() {
        assertEquals(
            List.of(
                "the plugin frontend-design@official has the name of the skill "
                    + Path.of(".agents", "skills", "frontend-design")
                    + " (set \"frontend-design@official\" to false under enabledPlugins in .claude/settings.json)"
            ),
            duplicated(List.of("playwright@official", "frontend-design@official"))
        );
    }

    @Test
    void acceptsAnEnabledPluginWithNoSkillOfItsName() {
        assertEquals(
            List.of(), duplicated(List.of("frontend@official", "frontend-design-system@official")),
            "a name that only begins like the other is another name"
        );
    }

    @Test
    void acceptsSettingsThatEnableNoPlugin() {
        assertEquals(List.of(), duplicated(List.of()));
    }

    private static List<String> duplicated(List<String> enabled) {
        Path root = new GitFixture("skill-plugin")
            .write(".agents/skills/frontend-design/SKILL.md", "# Design\n")
            .root();
        return Verdicts.offences(new SkillPluginCheck(root, enabled).findings(), "beside a skill of the same name");
    }
}

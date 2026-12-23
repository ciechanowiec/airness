package eu.ciechanowiec.airness.governance.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies that every committed skill manifest is read and named with its defects.
 */
class SkillManifestCheckTest {

    @Test
    void namesTheDefectsOfEachManifestUnderTheSkillDirectory() {
        Path root = new GitFixture("skills-broken")
            .write(".agents/skills/release/SKILL.md", "---\nname: release\ndescription: Use when releasing.\n---\n")
            .write(".agents/skills/nested/deploy/SKILL.md", "# Deploy\n")
            .write("docs/SKILL.md", "# Not a skill location\n")
            .root();
        SkillManifestCheck check = new SkillManifestCheck(root);
        assertEquals(
            List.of(
                Path.of(".agents", "skills", "nested", "deploy", "SKILL.md")
                    + " [frontmatter] file must open with valid \"---\" frontmatter"
            ),
            Verdicts.offences(check.findings(), "frontmatter an agent cannot use"),
            "a nested manifest is read and a SKILL.md outside the skill directory is not"
        );
        assertEquals(2, check.scanned(), "both manifests under the skill directory are read");
    }

    @Test
    void namesADirectoryNoAgentFindsASkillIn() {
        Path root = new GitFixture("skills-without-manifest")
            .write(".agents/skills/release/SKILL.md", "---\nname: release\ndescription: Use when releasing.\n---\n")
            .write(".agents/skills/release/reference/steps.md", "# Steps\n")
            .write(".agents/skills/notes/ideas.md", "# Ideas\n")
            .write(".agents/skills/README.md", "# Skills\n")
            .root();
        assertEquals(
            List.of(String.valueOf(Path.of(".agents", "skills", "notes"))),
            Verdicts.offences(new SkillManifestCheck(root).findings(), "hold no SKILL.md"),
            "a directory inside a skill and a file beside the skills are no skills"
        );
    }
}

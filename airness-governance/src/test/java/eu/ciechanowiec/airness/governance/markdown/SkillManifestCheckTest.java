package eu.ciechanowiec.airness.governance.markdown;

import static org.junit.jupiter.api.Assertions.assertAll;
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

    private static final String MANIFEST = ".agents/skills/release/SKILL.md";
    private static final String MANUAL = "disable-model-invocation: true";
    private static final String CODEX_MANUAL = "policy: {allow_implicit_invocation: false}";

    @Test
    void namesTheDefectsOfEachManifestUnderTheSkillDirectory() {
        Path root = new GitFixture("skills-broken")
            .write(MANIFEST, "---\nname: release\ndescription: Use when releasing.\n---\n")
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
            .write(MANIFEST, "---\nname: release\ndescription: Use when releasing.\n---\n")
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

    @Test
    void acceptsASkillEveryAgentTreatsTheSameWay() {
        assertAll(
            () -> assertEquals(List.of(), disagreeing("", "")),
            () -> assertEquals(List.of(), disagreeing("", "interface: {display_name: Release}")),
            () -> assertEquals(List.of(), disagreeing("", "policy: {allow_implicit_invocation: true}")),
            () -> assertEquals(List.of(), disagreeing("disable-model-invocation: false", "")),
            () -> assertEquals(List.of(), disagreeing(MANUAL, CODEX_MANUAL)),
            () -> assertEquals(List.of(), disagreeing(MANUAL, "policy: {allow_implicit_invocation: False}")),
            () -> assertEquals(List.of(), disagreeing(MANUAL, "policy:\n  allow_implicit_invocation: false"))
        );
    }

    @Test
    void namesASkillOnlySomeAgentsStartOnTheirOwn() {
        List<String> named = List.of(String.valueOf(Path.of(MANIFEST)));
        assertAll(
            () -> assertEquals(named, disagreeing(MANUAL, ""), "Codex has no policy file"),
            () -> assertEquals(named, disagreeing(MANUAL, "interface: {display_name: Release}"), "no policy"),
            () -> assertEquals(named, disagreeing(MANUAL, "policy: {allow_implicit_invocation: true}"), "allowed"),
            () -> assertEquals(named, disagreeing(MANUAL, "policy: ["), "a policy that does not parse"),
            () -> assertEquals(named, disagreeing(MANUAL, "policy: {[a, b]: false}"), "a key that is no text"),
            () -> assertEquals(named, disagreeing(MANUAL, "policy: {allow_implicit_invocation: no}"), "text to Codex"),
            () -> assertEquals(named, disagreeing(MANUAL, "policy: {allow_implicit_invocation: 'false'}"), "quoted"),
            () -> assertEquals(named, disagreeing("", CODEX_MANUAL), "only Codex is restricted"),
            () -> assertEquals(named, disagreeing("disable-model-invocation: false", CODEX_MANUAL), "explicit false")
        );
    }

    private static List<String> disagreeing(String setting, String policy) {
        GitFixture fixture = new GitFixture("skills-manual").write(
            MANIFEST, "---\nname: release\ndescription: Use when releasing.\n" + setting + "\n---\n"
        );
        if (!policy.isEmpty()) {
            fixture.write(".agents/skills/release/agents/openai.yaml", policy + "\n");
        }
        return Verdicts.offences(new SkillManifestCheck(fixture.root()).findings(), "start on their own");
    }
}

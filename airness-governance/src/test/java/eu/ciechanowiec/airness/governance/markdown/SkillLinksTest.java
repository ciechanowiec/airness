package eu.ciechanowiec.airness.governance.markdown;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * Verifies that every skill has exactly one link, that repair writes only links, and that it keeps whatever may be
 * somebody's work.
 */
class SkillLinksTest {

    private static final String LINKS = ".claude/skills";
    private static final String RELEASE = "release";
    private static final String RELEASE_LINK = LINKS + "/release";
    private static final String RELEASE_TARGET = "../../.agents/skills/release";
    private static final String UNLINKED = "holds no link to";
    private static final String ASTRAY = "do not lead to";
    private static final String OCCUPIED = "that are no link";
    private static final String SYNC = " (run mvn airness:assets-sync to repair the links)";

    private static GitFixture skills(String name, String... skills) {
        GitFixture fixture = new GitFixture(name).write("README.md", "# Project\n");
        for (String skill : skills) {
            fixture.write(".agents/skills/" + skill + "/SKILL.md", "# " + skill + "\n");
        }
        return fixture;
    }

    @SneakyThrows
    private static void link(Path root, String link, String target) {
        Path place = root.resolve(link);
        Files.createDirectories(place.getParent());
        Files.createSymbolicLink(place, Path.of(target));
    }

    @SneakyThrows
    private static String target(Path root, String link) {
        return Files.readSymbolicLink(root.resolve(link)).toString();
    }

    private static List<String> offences(Path root, String headline) {
        return Verdicts.offences(new SkillLinks(root).findings(), headline);
    }

    private static boolean clean(Path root) {
        return new SkillLinks(root).findings().stream().allMatch(Findings::clean);
    }

    @Test
    void acceptsOneLinkForEachSkillAndARepositoryWithoutSkills() {
        Path root = skills("links-sound", RELEASE, "review").root();
        link(root, RELEASE_LINK, RELEASE_TARGET);
        link(root, LINKS + "/review", "../../.agents/skills/review");
        assertAll(
            () -> assertTrue(clean(root)),
            () -> assertEquals(List.of(), new SkillLinks(root).repair()),
            () -> assertTrue(clean(skills("links-none").root()))
        );
    }

    @Test
    void createsTheLinkOfASkillThatHasNone() {
        Path root = skills("links-missing", RELEASE).root();
        assertEquals(List.of(Path.of(".agents", "skills", RELEASE) + SYNC), offences(root, UNLINKED));
        assertAll(
            () -> assertEquals(List.of(RELEASE_LINK), new SkillLinks(root).repair()),
            () -> assertEquals(RELEASE_TARGET, target(root, RELEASE_LINK)),
            () -> assertTrue(Files.isRegularFile(root.resolve(LINKS + "/release/SKILL.md"))),
            () -> assertTrue(clean(root))
        );
    }

    @Test
    void removesALinkWhoseSkillIsGoneAndCorrectsOneThatLeadsElsewhere() {
        Path root = skills("links-astray", RELEASE, "review").root();
        link(root, LINKS + "/retired", "../../.agents/skills/retired");
        link(root, RELEASE_LINK, "../../.agents/skills/review");
        link(root, LINKS + "/review", root.resolve(".agents/skills/review").toString());
        assertEquals(
            List.of(RELEASE_LINK + SYNC, LINKS + "/retired" + SYNC, LINKS + "/review" + SYNC),
            offences(root, ASTRAY), "a link with an absolute target breaks in every other clone"
        );
        new SkillLinks(root).repair();
        assertAll(
            () -> assertEquals(RELEASE_TARGET, target(root, RELEASE_LINK)),
            () -> assertEquals("../../.agents/skills/review", target(root, LINKS + "/review")),
            () -> assertTrue(Files.notExists(root.resolve(LINKS + "/retired"))),
            () -> assertTrue(clean(root))
        );
    }

    @Test
    @SneakyThrows
    void reportsWhatIsNoLinkAndNeverTouchesIt() {
        Path root = skills("links-occupied", RELEASE)
            .write(LINKS + "/release/SKILL.md", "Read the other file.\n")
            .write(LINKS + "/triage/SKILL.md", "# Triage\n")
            .root();
        assertAll(
            () -> assertEquals(2, offences(root, OCCUPIED).size()),
            () -> assertTrue(offences(root, OCCUPIED).getFirst().contains("move the skill to .agents/skills")),
            () -> assertEquals(List.of(), offences(root, UNLINKED), "one finding names the entry, not two"),
            () -> assertEquals(List.of(), new SkillLinks(root).repair())
        );
        assertEquals("Read the other file.\n", Files.readString(root.resolve(LINKS + "/release/SKILL.md")));
        assertEquals("# Triage\n", Files.readString(root.resolve(LINKS + "/triage/SKILL.md")));
    }

    @Test
    void reportsASkillOnlyGitHubCopilotReads() {
        Path root = skills("links-copilot", RELEASE).write(".github/skills/release/SKILL.md", "# Other\n").root();
        link(root, RELEASE_LINK, RELEASE_TARGET);
        assertEquals(
            List.of(
                Path.of(".github", "skills", RELEASE) + " (move the skill to .agents/skills, or delete it if it is only"
                    + " a pointer or a copy, then run mvn airness:assets-sync)"
            ),
            offences(root, "Entries of .github/skills"),
            "the skill would replace the shared one of the same name in one agent alone"
        );
    }

    @Test
    void reportsASkillOutsideTheRootAndNeverTouchesIt() {
        Path root = skills("links-nested", RELEASE)
            .write("apps/web/.agents/skills/example/SKILL.md", "Broken.\n")
            .write("apps/web/.agents/skills/example/reference/steps.md", "# Steps\n")
            .write("apps/web/.claude/skills/other/SKILL.md", "Broken.\n")
            .write("libs/.github/skills/third/SKILL.md", "Broken.\n")
            .write("templates/.agents/skills/packed/SKILL.md.fixture", "A template of a skill is none.\n")
            .root();
        link(root, RELEASE_LINK, RELEASE_TARGET);
        link(root, "apps/web/.claude/skills/example", "../../.agents/skills/example");
        link(root, "libs/.claude/skills", "../../.agents/skills");
        String move = " (move the skill to .agents/skills at the root of the repository, or delete it if it is only a"
            + " pointer or a copy, then run mvn airness:assets-sync)";
        assertAll(
            () -> assertEquals(
                Stream.of(
                    "apps/web/.agents/skills/example", "apps/web/.claude/skills/example",
                    "apps/web/.claude/skills/other", "libs/.claude/skills", "libs/.github/skills/third"
                ).map(skill -> Path.of(skill) + move).toList(),
                offences(root, "rather than at its root")
            ),
            () -> assertEquals(List.of(), new SkillLinks(root).repair())
        );
    }

    @Test
    void replacesOneLinkForTheWholeDirectoryByOneForEachSkill() {
        Path root = skills("links-whole", RELEASE, "review").root();
        link(root, LINKS, "../.agents/skills");
        assertEquals(List.of(Path.of(".claude", "skills") + SYNC), offences(root, ASTRAY));
        new SkillLinks(root).repair();
        assertAll(
            () -> assertEquals(RELEASE_TARGET, target(root, RELEASE_LINK)),
            () -> assertEquals("../../.agents/skills/review", target(root, LINKS + "/review")),
            () -> assertTrue(Files.isRegularFile(root.resolve(".agents/skills/release/SKILL.md"))),
            () -> assertTrue(clean(root))
        );
    }

    @Test
    void leavesASkillGitIgnoresToItsDeveloper() {
        Path root = skills("links-ignored", RELEASE)
            .write(".gitignore", ".agents/skills/mine/\n.claude/skills/own/\n")
            .write(".agents/skills/mine/SKILL.md", "# Mine\n")
            .write(LINKS + "/own/SKILL.md", "# Own\n")
            .root();
        link(root, RELEASE_LINK, RELEASE_TARGET);
        assertTrue(clean(root));
    }

    @Test
    void refusesToWriteThroughALinkedDirectory() {
        Path root = skills("links-parent", RELEASE).write("elsewhere/notes.md", "# Notes\n").root();
        link(root, ".claude", "elsewhere");
        SkillLinks links = new SkillLinks(root);
        IllegalStateException refusal = assertThrows(IllegalStateException.class, links::repair);
        assertAll(
            () -> assertTrue(String.valueOf(refusal.getMessage()).contains(".claude")),
            () -> assertTrue(Files.notExists(root.resolve("elsewhere/skills")), "nothing is written through the link")
        );
    }
}

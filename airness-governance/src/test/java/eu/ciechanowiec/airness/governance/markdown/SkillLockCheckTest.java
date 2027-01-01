package eu.ciechanowiec.airness.governance.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies that a skill lock file is refused wherever a commit would carry it.
 */
class SkillLockCheckTest {

    private static final String LOCK = "skills-lock.json";
    private static final String CONTENT = "{\"version\": 1, \"skills\": {}}\n";
    private static final String REPAIR = ": Delete skills-lock.json. This repository owns its skills. First record the"
        + " source of each imported skill in the license or metadata field of its SKILL.md.";

    @Test
    void refusesALockAtTheRoot() {
        GitFixture fixture = new GitFixture("skill-lock-root").write(LOCK, CONTENT);
        assertEquals(List.of(LOCK + REPAIR), locks(fixture), "a lock not staged yet is refused");
        assertEquals(List.of(LOCK + REPAIR), locks(fixture.stage()), "a lock Git tracks is refused");
    }

    @Test
    void refusesALockInANestedDirectory() {
        GitFixture fixture = new GitFixture("skill-lock-nested").write("apps/web/skills-lock.json", CONTENT);
        assertEquals(List.of(Path.of("apps", "web", LOCK) + REPAIR), locks(fixture));
    }

    @Test
    void passesOverALockGitIgnores() {
        GitFixture fixture = new GitFixture("skill-lock-ignored")
            .write(".gitignore", "skills-lock.json\n")
            .write(LOCK, CONTENT)
            .write("apps/web/skills-lock.json", CONTENT);
        assertEquals(List.of(), locks(fixture));
    }

    private static List<String> locks(GitFixture fixture) {
        return Verdicts.offences(new SkillLockCheck(fixture.root()).findings(), "Skill lock files");
    }
}

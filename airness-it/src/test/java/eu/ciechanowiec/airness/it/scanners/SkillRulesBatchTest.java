package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class SkillRulesBatchTest {

    @Test
    void skillsNameTheMissingFrontmatterAndTheMissingLink() {
        assertAll(
            () -> assertTrue(
                Run.BATCH.matches("[.]agents/skills/Release_Notes/SKILL[.]md [\\[]frontmatter[]]"), Run.BATCH::toString
            ),
            () -> assertTrue(
                Run.BATCH.matches(
                    "[.]agents/skills/Release_Notes [(]run mvn airness:assets-sync to repair the links[)]"
                ),
                Run.BATCH::toString
            )
        );
    }

    @Test
    void skillsNameTheLockFileOfASkillInstaller() {
        assertTrue(
            Run.BATCH.matches(
                "docs/skills-lock[.]json: Delete skills-lock[.]json[.] This repository owns its skills[.]"
            ),
            Run.BATCH::toString
        );
    }

    @Test
    void skillsNameTheEnabledPluginWithTheNameOfASkill() {
        assertTrue(
            Run.BATCH.matches(
                "the plugin Release_Notes@example has the name of the skill [.]agents/skills/Release_Notes [(]set"
            ),
            Run.BATCH::toString
        );
    }

    /**
     * The report-only build of the consumer that carries every planted defect.
     */
    private static final class Run {

        private static final Execution BATCH = GenericRuleFixtures.batch();
    }
}

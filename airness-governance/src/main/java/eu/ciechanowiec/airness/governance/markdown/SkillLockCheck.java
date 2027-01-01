package eu.ciechanowiec.airness.governance.markdown;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.List;

/**
 * No directory of the repository holds a {@code skills-lock.json}, the file in which a skill installer records the
 * source and the hash of each skill it copied.
 *
 * <p>A repository owns its skills and edits them, so the hashes go stale, and nothing in the build reads them. The
 * file is reported and never deleted, because it may be the only record of where the skills came from.
 */
public final class SkillLockCheck {

    private static final String LOCK = "skills-lock.json";
    private static final String PRESENT = "Skill lock files, which nothing in the build reads";
    private static final String REPAIR = ": Delete skills-lock.json. This repository owns its skills. First record the"
        + " source of each imported skill in the license or metadata field of its SKILL.md.";

    private final Path root;

    /**
     * Names the working tree that must hold no skill lock file.
     *
     * @param root the working tree root
     */
    public SkillLockCheck(Path root) {
        this.root = root;
    }

    /**
     * Every skill lock file a commit would carry. One Git ignores is left out.
     *
     * @return the verdict of the one rule
     */
    public List<Findings> findings() {
        List<String> locks = Repository.trackedFiles(this.root).stream()
            .filter(file -> LOCK.equals(String.valueOf(file.getFileName())))
            .map(this.root::relativize)
            .sorted()
            .map(lock -> lock + REPAIR)
            .toList();
        return List.of(new Findings(PRESENT, locks));
    }
}

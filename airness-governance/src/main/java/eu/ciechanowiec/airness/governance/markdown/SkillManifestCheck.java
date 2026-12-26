package eu.ciechanowiec.airness.governance.markdown;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Every agent skill under {@code .agents/skills} holds a manifest with the frontmatter an agent needs to
 * discover and invoke it, and either every agent may start a skill on its own or none may.
 *
 * <p>The manifests are found in the committable tree, so a new skill is checked before it is committed. A
 * repository with no skill passes over an empty set.
 */
public final class SkillManifestCheck {

    /**
     * The file name of a skill manifest.
     */
    static final String MANIFEST = "SKILL.md";
    private static final Path SKILLS = Path.of(".agents", "skills");
    private static final String BROKEN
        = "Agent skill manifests whose frontmatter an agent cannot use (repair the frontmatter)";

    private static final String ABSENT
        = "Directories of .agents/skills that hold no SKILL.md, so no agent finds a skill there"
            + " (add the manifest, or move what they hold beside the skill that uses it)";

    private static final String DISAGREEING
        = "Agent skills that some agents start on their own and others only when asked (for a skill started only"
            + " when asked, set disable-model-invocation: true in SKILL.md and allow_implicit_invocation: false under"
            + " policy in " + CodexSkillPolicy.FILE + " beside it, otherwise set neither)";

    private final Path root;
    private final List<Path> files;
    private final List<Path> manifests;

    /**
     * Names the working tree whose skill manifests are read.
     *
     * @param root the working tree root
     */
    public SkillManifestCheck(Path root) {
        this.root = root;
        this.files = Repository.trackedFiles(root).stream()
            .filter(file -> root.relativize(file).startsWith(SKILLS))
            .sorted()
            .toList();
        this.manifests = this.files.stream()
            .filter(file -> MANIFEST.equals(String.valueOf(file.getFileName())))
            .toList();
    }

    /**
     * How many skill manifests the check reads.
     *
     * @return the manifest count
     */
    public int scanned() {
        return this.manifests.size();
    }

    /**
     * The frontmatter defects of every manifest, each naming its file, and the directories that hold none,
     * and the skills whose two manual-only settings disagree.
     *
     * @return one verdict per rule
     */
    public List<Findings> findings() {
        List<String> broken = this.manifests.stream()
            .flatMap(
                manifest -> parsed(manifest)
                    .violations(directory(manifest)).stream()
                    .map(violation -> this.root.relativize(manifest) + " " + violation)
            ).toList();
        return List.of(
            new Findings(BROKEN, broken),
            new Findings(ABSENT, this.withoutManifest()),
            new Findings(DISAGREEING, this.disagreeing())
        );
    }

    private List<String> disagreeing() {
        return this.manifests.stream()
            .filter(manifest -> parsed(manifest).manualOnly() != this.manualOnlyInCodex(manifest))
            .map(manifest -> String.valueOf(this.root.relativize(manifest)))
            .toList();
    }

    // Only a policy the repository carries counts: one Git ignores reaches no other checkout.
    private boolean manualOnlyInCodex(Path manifest) {
        return Optional.of(manifest.resolveSibling(CodexSkillPolicy.FILE))
            .filter(this.files::contains)
            .flatMap(Repository::readText)
            .filter(CodexSkillPolicy::manualOnly)
            .isPresent();
    }

    private List<String> withoutManifest() {
        Path skills = this.root.resolve(SKILLS);
        return this.files.stream()
            .map(skills::relativize)
            .filter(file -> file.getNameCount() > 1)
            .map(file -> file.getName(0))
            .distinct()
            .filter(skill -> !this.manifests.contains(skills.resolve(skill).resolve(MANIFEST)))
            .map(skill -> String.valueOf(SKILLS.resolve(skill)))
            .toList();
    }

    private static SkillManifest parsed(Path manifest) {
        return SkillManifest.parse(Repository.readText(manifest).orElse(""));
    }

    private static String directory(Path manifest) {
        return Optional.ofNullable(manifest.getParent())
            .map(Path::getFileName)
            .map(String::valueOf)
            .orElse("");
    }
}

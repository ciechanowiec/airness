package eu.ciechanowiec.airness.governance.markdown;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Each skill is stored once, under {@code .agents/skills}, and {@code .claude/skills} holds one link to each and
 * nothing else.
 *
 * <p>Most coding agents read {@code .agents/skills}, and Claude Code reads {@code .claude/skills} alone. A skill kept
 * in one of the two is missing for half of the agents, and one kept in both is two copies that drift apart. A
 * link gives every agent the same file, and Claude Code follows a link to the directory of a skill. GitHub Copilot also
 * reads {@code .github/skills}, and ahead of the shared directory, so a skill there is reported too.
 *
 * <p>A link carries nothing of its own, so {@link #repair()} creates, corrects and removes links freely. A directory
 * or a file standing where a link belongs may hold somebody's work, so it is reported and never touched.
 */
public final class SkillLinks {

    private static final Path SKILLS = Path.of(".agents", "skills");
    private static final Path CLAUDE = Path.of(".claude");
    private static final Path LINKS = CLAUDE.resolve("skills");
    private static final Path COPILOT = Path.of(".github", "skills");
    private static final Path UPWARD = Path.of("..", "..");
    private static final int NAME = 2;
    private static final String SYNC = " (run mvn airness:assets-sync to repair the links)";
    private static final String MOVE = " (move the skill to .agents/skills, or delete it if it is only a pointer or a"
        + " copy, then run mvn airness:assets-sync)";
    private static final String UNLINKED = "Agent skills that .claude/skills holds no link to, so Claude Code never"
        + " sees them";
    private static final String ASTRAY = "Links in .claude/skills that do not lead to the skill of the same name in"
        + " .agents/skills";
    private static final String OCCUPIED = "Entries of .claude/skills that are no link, so other agents never see them"
        + " or two copies drift apart";
    private static final String COPILOT_ONLY = "Entries of .github/skills, which GitHub Copilot reads before the shared"
        + " skills and other agents never see";

    private final Path root;
    private final Set<String> skills;
    private final Set<String> entries;
    private final Set<String> copilotOnly;

    /**
     * Reads which skills the working tree holds and what stands where their links belong. What Git ignores, such
     * as a skill a developer keeps for themselves, is left out.
     *
     * @param root the working tree root
     */
    public SkillLinks(Path root) {
        this.root = root;
        List<Path> files = Repository.trackedFiles(root).stream().map(root::relativize).toList();
        this.skills = names(files, SKILLS, path -> path.getNameCount() > NAME + 1);
        this.entries = names(files, LINKS, _ -> true);
        this.copilotOnly = names(files, COPILOT, _ -> true);
    }

    /**
     * The ways the links and the skills can disagree.
     *
     * @return one verdict per rule
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(UNLINKED, this.unlinked().map(name -> SKILLS.resolve(name) + SYNC).toList()),
            new Findings(ASTRAY, this.astray().map(link -> link + SYNC).toList()),
            new Findings(OCCUPIED, this.occupied().map(name -> LINKS.resolve(name) + MOVE).toList()),
            new Findings(COPILOT_ONLY, this.copilotOnly.stream().map(name -> COPILOT.resolve(name) + MOVE).toList())
        );
    }

    /**
     * Creates each missing link, corrects each that leads elsewhere, and removes each whose skill is gone. Whatever
     * is no link stays as it is.
     *
     * @return the repository-relative links written or removed
     * @throws IllegalStateException when a directory above the links is a link itself, which would carry the change
     *                               outside the place it is meant for
     */
    public List<String> repair() {
        List<Path> astray = this.astray().toList();
        List<Path> missing = this.unlinked().map(LINKS::resolve).toList();
        if (!astray.isEmpty() || !missing.isEmpty()) {
            this.refuseLinkedParent();
        }
        astray.forEach(link -> remove(this.root.resolve(link)));
        List<Path> written = Stream.concat(missing.stream(), astray.stream().filter(this::leadsToSkill))
            .distinct()
            .toList();
        written.forEach(this::create);
        return Stream.concat(astray.stream(), written.stream()).distinct().map(SkillLinks::slashed).sorted().toList();
    }

    private Stream<String> unlinked() {
        return this.skills.stream()
            .filter(
                name -> this.wholeLinked() || !Files.exists(
                    this.root.resolve(LINKS).resolve(name), LinkOption.NOFOLLOW_LINKS
                )
            );
    }

    // The whole directory standing as one link is astray too: it is replaced by a link for each skill, the form
    // Claude Code documents.
    private Stream<Path> astray() {
        return this.wholeLinked()
            ? Stream.of(LINKS)
            : this.entries.stream()
                .map(LINKS::resolve)
                .filter(link -> Files.isSymbolicLink(this.root.resolve(link)))
                .filter(link -> !this.leadsToSkill(link) || !target(name(link)).equals(this.read(link)));
    }

    private Stream<String> occupied() {
        return this.entries.stream()
            .filter(_ -> !this.wholeLinked())
            .filter(name -> !Files.isSymbolicLink(this.root.resolve(LINKS).resolve(name)));
    }

    private boolean wholeLinked() {
        return Files.isSymbolicLink(this.root.resolve(LINKS));
    }

    private boolean leadsToSkill(Path link) {
        return !LINKS.equals(link) && this.skills.contains(name(link));
    }

    private Path read(Path link) {
        try {
            return Files.readSymbolicLink(this.root.resolve(link));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the link " + link, exception);
        }
    }

    private void refuseLinkedParent() {
        if (Files.isSymbolicLink(this.root.resolve(CLAUDE))) {
            throw new IllegalStateException(
                "The links to the skills belong in a directory of the repository, and this one is a link: " + CLAUDE
            );
        }
    }

    private static Set<String> names(Collection<Path> files, Path directory, Predicate<Path> counted) {
        return files.stream()
            .filter(file -> file.startsWith(directory) && file.getNameCount() > NAME)
            .filter(counted)
            .map(file -> String.valueOf(file.getName(NAME)))
            .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Path target(String name) {
        return UPWARD.resolve(SKILLS).resolve(name);
    }

    private static String name(Path link) {
        return String.valueOf(link.getFileName());
    }

    private static String slashed(Path path) {
        return path.toString().replace('\\', '/');
    }

    private static void remove(Path link) {
        try {
            Files.delete(link);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not remove the link " + link, exception);
        }
    }

    private void create(Path link) {
        try {
            Files.createDirectories(this.root.resolve(LINKS));
            Files.createSymbolicLink(this.root.resolve(link), target(name(link)));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not create the link " + link, exception);
        }
    }
}

package eu.ciechanowiec.airness.governance.asset;

import eu.ciechanowiec.airness.governance.Findings;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The shared settings of the agent runtime deny no edit of a file the harness pins or a generator
 * writes.
 *
 * <p>The runtime also applies an {@code Edit(...)} denial to shell commands that only read the file, such as a
 * {@code sed} that prints the lines between two patterns, so a denial of a file an agent must read stops the
 * step that reads it. A pinned file needs no denial, because the asset check reports one that differs from its
 * shipped bytes, whichever agent or person edited it.
 *
 * <p>A denial is matched by the file it names, in each spelling the runtime resolves to the repository root, so a
 * denial of one file an owned glob covers is refused with the glob. A denial that holds a {@code *} names no
 * single file and is refused only when it repeats an owned glob: any other pattern is the project's own, as is a
 * denial of any other file.
 *
 * @param owned every repository-relative path or glob the harness pins or a generator writes
 * @param deny  the deny rules of the shared settings
 */
public record OwnedFileDenial(Collection<String> owned, List<String> deny) {

    private static final String DENIED
        = "Edit denials of files the harness pins or a generator writes, which also stop an agent from reading them"
            + " (run mvn airness:assets-sync, which removes each from permissions.deny in .claude/settings.json)";
    // A path after two slashes starts at the root of the file system, and one after a tilde at the home directory.
    private static final Pattern DENIAL = Pattern.compile("Edit\\((?:\\./|/)?(?<path>[^/~].*)\\)");
    private static final String WILDCARD = "*";

    /**
     * Copies both collections, so the verdict cannot change after it was asked for.
     *
     * @param owned every repository-relative path or glob the harness pins or a generator writes
     * @param deny  the deny rules of the shared settings
     */
    public OwnedFileDenial {
        owned = List.copyOf(owned);
        deny = List.copyOf(deny);
    }

    /**
     * The deny rules that name an owned file.
     *
     * @return the rules as the settings spell them, in their order, each once
     */
    public List<String> rules() {
        return this.deny.stream().filter(this::refused).distinct().toList();
    }

    /**
     * The deny rules the shared settings must not hold.
     *
     * @return the verdict
     */
    public List<Findings> findings() {
        return List.of(new Findings(DENIED, this.rules()));
    }

    private boolean refused(String rule) {
        Matcher denial = DENIAL.matcher(rule);
        return denial.matches() && this.owns(denial.group("path"));
    }

    private boolean owns(String path) {
        boolean listed = this.owned.contains(path);
        boolean covered = !path.contains(WILDCARD) && this.owned.stream().anyMatch(glob -> covers(glob, path));
        return listed || covered;
    }

    private static boolean covers(String glob, String path) {
        return FileSystems.getDefault().getPathMatcher("glob:" + glob).matches(Path.of(path));
    }
}

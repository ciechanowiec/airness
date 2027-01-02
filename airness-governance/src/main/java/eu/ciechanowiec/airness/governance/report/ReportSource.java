package eu.ciechanowiec.airness.governance.report;

import eu.ciechanowiec.airness.governance.GitPlumbing;
import java.nio.file.Path;
import java.util.List;

/**
 * The exact authored tree a report describes.
 *
 * @param commit       complete source commit
 * @param fingerprint  committable content digest
 * @param generatedAt  generation timestamp in UTC
 * @param draftReasons reasons this report is not complete release evidence
 */
public record ReportSource(String commit, String fingerprint, String generatedAt, List<String> draftReasons) {

    /**
     * The draft reason a working tree with uncommitted changes carries.
     */
    public static final String DIRTY = "The examined source code contained changes that aren't part of the "
        + "xref:#source-commit[stated Git commit].";

    /**
     * How the draft reason of an image whose components nobody listed ends.
     */
    public static final String UNEXAMINED_IMAGE = "because the build didn't examine the image.";

    public ReportSource {
        draftReasons = List.copyOf(draftReasons);
    }

    /**
     * Whether the working tree had uncommitted changes when the report was generated.
     *
     * @return whether no commit describes the reported source
     */
    public boolean dirty() {
        return this.draftReasons.contains(DIRTY);
    }

    /**
     * Whether a complete build ran the checks and enforced them. Uncommitted changes and an unexamined image make the
     * report a draft, but say nothing against the checks.
     *
     * @return whether no draft reason is about the checks
     */
    public boolean checked() {
        return this.draftReasons.stream()
            .allMatch(reason -> DIRTY.equals(reason) || reason.endsWith(UNEXAMINED_IMAGE));
    }

    /**
     * Reads the source identity directly from Git.
     *
     * @param root        repository root
     * @param generatedAt supplied UTC time
     * @return source identity and dirty-tree draft status
     */
    public static ReportSource read(Path root, String generatedAt) {
        String commit = GitPlumbing.run(root, List.of("rev-parse", "HEAD")).strip();
        // Pinned, because status.showUntrackedFiles=no would otherwise hide a new file from the dirty verdict.
        boolean dirty = !GitPlumbing.run(root, List.of("status", "--porcelain", "--untracked-files=normal"))
            .isBlank();
        List<String> reasons = dirty ? List.of(DIRTY) : List.of();
        return new ReportSource(commit, TreeFingerprint.from(root), generatedAt, reasons);
    }
}

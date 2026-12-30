package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the images of a module's node projects hold beside its npm packages, as far as a node project's allowlist
 * answers for it.
 *
 * @param findings the findings of the language packages and runtimes of each node project's images, by its directory
 * @param unlisted the directories of the node projects not every image of which was listed, whose allowlist can name a
 *                 finding nobody has seen
 */
public record HeldFindings(Map<Path, List<OsvAdvisory>> findings, Set<Path> unlisted) {

    /**
     * Copies both collections, so the findings cannot change after they were read.
     *
     * @param findings the findings of each node project's images
     * @param unlisted the directories of the node projects not every image of which was listed
     */
    public HeldFindings {
        findings = Map.copyOf(findings);
        unlisted = Set.copyOf(unlisted);
    }

    List<OsvAdvisory> of(Path directory) {
        return this.findings.getOrDefault(directory, List.of());
    }

    boolean listed(Path directory) {
        return !this.unlisted.contains(directory);
    }
}

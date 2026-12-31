package eu.ciechanowiec.airness.maven.image;

import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Where the image check reads its verdicts from.
 *
 * @param osv      the vulnerability database
 * @param images   the host's Docker client with the pinned scanner
 * @param releases the newer releases of a base on Docker Hub
 * @param today    the date the harness records its accounts on and holds the time limit of a finding to
 * @param log      where the findings of an image that await a fix are counted
 */
public record ImageLookups(
    OsvScan osv, DockerImages images, Function<String, Optional<String>> releases, LocalDate today,
    Consumer<String> log
) {

    private static final char PATH_SEPARATOR = '/';
    private static final char TAG_SEPARATOR = ':';
    private static final char DIGEST_SEPARATOR = '@';

    /**
     * The advisories OSV reports for the packages an image holds.
     *
     * @param inventory the packages the image holds
     * @param evidence  the image's evidence, whose Dockerfile decides how its packages are queried
     * @param module    the module the image belongs to
     * @return the advisories
     */
    public List<OsvAdvisory> findings(ImageInventory inventory, ImageEvidence evidence, String module) {
        return this.osv.findingsOf(inventory.queries(evidence.dockerfile()), module);
    }

    /**
     * An image the Dockerfile could build from instead, with the packages it holds and the advisories that reach
     * them.
     *
     * @param reference the candidate image
     * @param evidence  the evidence of the image it would replace
     * @param module    the module the image belongs to
     * @return the candidate
     */
    public ImageCandidate candidate(String reference, ImageEvidence evidence, String module) {
        ImageInventory release = ImageInventory.of(this.images.packages(reference));
        return ImageCandidate.of(reference, release, this.findings(release, evidence, module));
    }

    /**
     * The images a base could move to: the release its tag names today, when the Dockerfile pins another, then
     * the newest release on Docker Hub.
     *
     * @param base the base image reference
     * @return the candidate references, each once
     */
    public Stream<String> candidates(String base) {
        Stream<String> rebuilt = tagged(base).map(this.images::current)
            .filter(current -> !digest(current).equals(digest(base))).stream();
        Stream<String> newer = this.releases.apply(base).map(this.images::current).stream();
        return Stream.concat(rebuilt, newer).distinct();
    }

    // The reference without its digest, when it names a tag.
    private static Optional<String> tagged(String reference) {
        int at = reference.indexOf(DIGEST_SEPARATOR);
        String named = at < 0 ? reference : reference.substring(0, at);
        return named.lastIndexOf(TAG_SEPARATOR) > named.lastIndexOf(PATH_SEPARATOR) ? Optional.of(named)
            : Optional.empty();
    }

    private static String digest(String reference) {
        int at = reference.indexOf(DIGEST_SEPARATOR);
        return at < 0 ? "" : reference.substring(at + 1);
    }
}

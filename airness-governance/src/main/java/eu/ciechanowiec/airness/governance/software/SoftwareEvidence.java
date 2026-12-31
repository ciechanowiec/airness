package eu.ciechanowiec.airness.governance.software;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * How a report came to be.
 *
 * @param created  when the build created it, which is when it searched the open source databases
 * @param scanned  the state of the National Vulnerability Database it read
 * @param sbomFile the name of the SBOM beside the report
 * @param sbomHash the SHA-256 checksum of that file
 * @param drafts   the reasons the report is a draft, each a sentence, empty for a final one
 * @param checked  whether a complete build ran and enforced the checks the report states the results of
 * @param traits   the checks that apply to this project alone
 */
public record SoftwareEvidence(
    Instant created, Instant scanned, String sbomFile, String sbomHash, List<String> drafts, boolean checked,
    Set<Trait> traits
) {

    public SoftwareEvidence {
        drafts = List.copyOf(drafts);
        traits = Set.copyOf(traits);
    }

    /**
     * What a project has that brings checks of its own.
     */
    public enum Trait {

        /**
         * Pages the browser sweep visits.
         */
        BROWSER,

        /**
         * A running application that a scan sends attack requests to.
         */
        PROBED,

        /**
         * Stored content whose access rules are checked.
         */
        CONTENT
    }
}

package eu.ciechanowiec.airness.maven.image;

import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import java.util.List;

/**
 * What judging one image came back with.
 *
 * @param system   the other system findings as reported, harness accounts included
 * @param overdue  the findings of the base's system packages whose time to await a release with the fix is over, still
 *                 open to the exceptions the module recorded
 * @param language the language findings, still open to the node project's allowlist
 * @param repairs  the repairs, each printed while a finding it answers is open
 */
public record ImageVerdict(
    List<ReportAdvisory> system, List<OsvAdvisory> overdue, List<OsvAdvisory> language, List<ImageRepair> repairs
) {

    public ImageVerdict {
        system = List.copyOf(system);
        overdue = List.copyOf(overdue);
        language = List.copyOf(language);
        repairs = List.copyOf(repairs);
    }

    /**
     * The verdict of an image that holds no finding.
     *
     * @return a verdict with nothing in it
     */
    public static ImageVerdict none() {
        return new ImageVerdict(List.of(), List.of(), List.of(), List.of());
    }
}

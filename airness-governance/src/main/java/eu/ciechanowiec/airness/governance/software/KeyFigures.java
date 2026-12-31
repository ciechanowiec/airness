package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import java.util.List;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The numbers the abstract of the report opens with.
 */
@UtilityClass
final class KeyFigures {

    private static final String RED = "#B3261E";

    static List<Bar> of(SoftwareReport report) {
        long included = report.components().stream()
            .filter(component -> component.group() == ComponentGroup.INCLUDED).count();
        long refused = report.components().stream()
            .filter(component -> component.level() == LicenseClass.OUTSIDE_POLICY).count();
        Stream<Bar> always = Stream.of(
            new Bar(
                worded(included, "included\ncomponent", "included\ncomponents"), Math.toIntExact(included), Bar.BLUE
            ),
            alarming(
                refused, worded(
                    refused, "component without\nan allowed license", "components without\nan allowed license"
                ), RED
            ),
            alarming(
                count(report, SoftwareFinding.Status.OPEN), worded(
                    count(report, SoftwareFinding.Status.OPEN), "vulnerability that\nrequires a fix",
                    "vulnerabilities that\nrequire a fix"
                ), RED
            )
        );
        long awaiting = count(report, SoftwareFinding.Status.AWAITING);
        Bar update = alarming(
            awaiting, worded(awaiting, "vulnerability\nawaiting an update", "vulnerabilities\nawaiting an update"),
            Bar.AMBER
        );
        return Stream.concat(always, report.images().isEmpty() ? Stream.empty() : Stream.of(update)).toList();
    }

    private static long count(SoftwareReport report, SoftwareFinding.Status status) {
        return report.findings().stream().filter(finding -> finding.status() == status).count();
    }

    private static Bar alarming(long number, String label, String color) {
        return new Bar(label, Math.toIntExact(number), number > 0 ? color : Bar.BLUE);
    }

    private static String worded(long number, String one, String many) {
        return number == 1 ? one : many;
    }
}

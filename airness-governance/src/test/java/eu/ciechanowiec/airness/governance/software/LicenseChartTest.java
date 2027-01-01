package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LicenseChartTest {

    private static final int KINDS = 10;

    @Test
    void combinesTheLessFrequentLicensesInOneBar() {
        List<SoftwareComponent> included = Stream.concat(
            Stream.of(licensed("MIT"), licensed("MIT")),
            IntStream.range(0, KINDS).mapToObj(index -> licensed("License-" + index))
        ).toList();
        LicenseChart chart = LicenseChart.of(included);
        assertEquals(new Bar("MIT", 2, Bar.BLUE), chart.bars().getFirst());
        assertEquals(new Bar("Other licenses", 3, Bar.GRAY), chart.bars().getLast());
        assertEquals(3, chart.rest());
        assertEquals(0, chart.hidden());
        assertFalse(chart.choice());
    }

    @Test
    void knowsWhatAReaderHasToBeTold() {
        LicenseChart chart = LicenseChart.of(
            List.of(
                licensed("MPL-2.0 OR Apache-2.0"), licensed("MIT AND ISC"),
                SoftwareReports.judged(
                    SoftwareReports.component("weak", "1", ComponentGroup.INCLUDED, "EPL-2.0"),
                    LicenseClass.WEAK_COPYLEFT
                ), licensed("")
            )
        );
        assertTrue(chart.choice() && chart.joint() && chart.mild() && chart.weak());
        assertTrue(chart.bars().contains(new Bar("MPL-2.0 or Apache-2.0", 1, Bar.BLUE)));
        assertTrue(chart.bars().contains(new Bar("EPL-2.0", 1, Bar.AMBER)));
        assertTrue(chart.bars().contains(new Bar("Not stated", 1, Bar.BLUE)));
    }

    @Test
    void shortensALabelBetweenWords() {
        assertEquals(
            "A license with a very long name that ...",
            LicenseChart.of(List.of(licensed("A license with a very long name that nobody reads"))).bars().getFirst()
                .label()
        );
    }

    @Test
    void countsTheLicensesOfAChoiceThatIsTooLongForALabel() {
        List<String> labels = LicenseChart.of(
            List.of(
                licensed("EPL-2.0 OR GPL-2.0-with-classpath-exception"),
                licensed("EPL-2.0 OR GPL-2.0-with-classpath-exception OR BSD-3-Clause")
            )
        ).bars().stream().map(Bar::label).toList();
        assertEquals(List.of("EPL-2.0 or another", "EPL-2.0 or 2 others"), labels);
    }

    private static SoftwareComponent licensed(String license) {
        return SoftwareReports.component("kit", "1", ComponentGroup.INCLUDED, license);
    }
}

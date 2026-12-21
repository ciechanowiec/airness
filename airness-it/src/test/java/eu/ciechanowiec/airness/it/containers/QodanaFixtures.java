package eu.ciechanowiec.airness.it.containers;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.io.IOException;
import java.util.List;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The Qodana consumer, which carries the shapes the dropped inspections reported and a source for every case of the
 * early analysis inventory that Qodana judges, its Qodana run, and then the run of a worktree linked to it once its
 * sources are committed, each run once, in that order.
 */
@UtilityClass
final class QodanaFixtures {

    private static final String SARIF = "target/qodana/qodana.sarif.json";
    private static final String QODANA = "airness:qodana";
    private static final String INVENTORY = "airness-governance/src/test/resources/early-analysis.xml";

    // Writes the source of every Qodana case of the early analysis inventory into a package of its own.
    private static final String EARLY_SOURCES = """
        from pathlib import Path
        import sys
        import xml.etree.ElementTree as ET

        inventory = ET.parse(sys.argv[1])
        destination = Path(sys.argv[2]) / 'src/main/java'
        for index, rule in enumerate(inventory.findall("rule[@tool='Qodana']")):
            for number, case in enumerate(rule.findall('case')):
                package = f'org.sample.early.rule{index}.case{number}'
                directory = destination / package.replace('.', '/')
                directory.mkdir(parents=True, exist_ok=True)
                source = case.findtext('source').replace('package example;', f'package {package};')
                (directory / 'Sample.java').write_text(source)
        """;

    // Fails when Qodana reports a number of findings at a case's source other than the inventory names for it.
    private static final String EARLY_FINDINGS = """
        from collections import Counter
        import json
        from pathlib import Path
        import sys
        import xml.etree.ElementTree as ET

        inventory = ET.parse(sys.argv[1])
        report = json.loads(Path(sys.argv[2]).read_text())
        findings = Counter(
            (finding['ruleId'], location['physicalLocation']['artifactLocation']['uri'])
            for run in report['runs']
            for finding in run.get('results', [])
            for location in finding.get('locations', [])
        )
        problems = []
        for index, rule in enumerate(inventory.findall("rule[@tool='Qodana']")):
            for number, case in enumerate(rule.findall('case')):
                path = f'src/main/java/org/sample/early/rule{index}/case{number}/Sample.java'
                expected = int(case.get('original', case.get('findings')))
                actual = findings[rule.get('name'), path]
                if actual != expected:
                    problems.append(f'{rule.get("name")} at {path}: expected {expected}, got {actual}')
        for problem in problems:
            print(problem, file=sys.stderr)
        sys.exit(bool(problems))
        """;

    private static final String BODY = "The fixture holds a sealed hierarchy, an over-coupled class, a class inside "
        + "the band that moved, a JDK-heavy class, a chart named in domain words, an enum of one constant, a budget "
        + "counted in long units, a run of soundings holding its bounds and tables as constants and a class carrying "
        + "eight values of its own, so the profile has something to be read against.";

    /**
     * The Qodana run of the consumer, enforcing.
     *
     * @return the finished build
     */
    static Execution profile() {
        return Profile.RUN;
    }

    /**
     * The check that every early counterpart agrees with Qodana on the sources they share.
     *
     * @return the finished check, which exits with 0 when they agree
     */
    static Execution earlyFindings() {
        return Profile.EARLY;
    }

    /**
     * Whether the report of the Qodana run exists and a line of it matches.
     *
     * @param pattern a regular expression found within one line
     * @return whether a line matches
     */
    static boolean reported(String pattern) {
        return Profile.CONSUMER.fileMatches(SARIF, pattern);
    }

    /**
     * Whether the report of the Qodana run exists and no line of it matches.
     *
     * @param pattern a regular expression found within one line
     * @return whether the report exists and no line matches
     */
    static boolean unreported(String pattern) {
        return Profile.CONSUMER.read(SARIF).isPresent() && !Profile.CONSUMER.fileMatches(SARIF, pattern);
    }

    /**
     * The Qodana run of a worktree linked to the consumer, once the consumer's sources are committed.
     *
     * @return the finished build
     */
    static Execution worktree() {
        return Worktree.RUN;
    }

    private static final class Profile {

        private static final Consumer CONSUMER = created();
        private static final Execution RUN = CONSUMER.maven("qodana_profile", QODANA);
        private static final Execution EARLY = CONSUMER.run(
            "qodana_early_findings",
            List.of("python3", "-c", EARLY_FINDINGS, inventory(), CONSUMER.directory().resolve(SARIF).toString())
        );

        @SneakyThrows
        private static Consumer created() {
            Consumer consumer = Consumer.copy("qodana-profile")
                .copyFrom(Harness.fixture("containers/qodana"), "src/main/java/org/sample")
                .copyFrom(Harness.fixture("containers/ProbeTest.java"), "src/test/java/org/sample/probe/ProbeTest.java")
                .commit("test(it): carry the shapes the dropped inspections reported", BODY);
            Execution written = consumer.run(
                "qodana_early_sources",
                List.of("python3", "-c", EARLY_SOURCES, inventory(), consumer.directory().toString())
            );
            if (written.status() != 0) {
                throw new IOException("writing the early Qodana sources failed" + System.lineSeparator() + written);
            }
            return consumer;
        }

        private static String inventory() {
            return Harness.repository().resolve(INVENTORY).toString();
        }
    }

    // Reading the consumer of the Profile holder runs every build of that holder first, so the worktree is made
    // only once the consumer's own Qodana run is over.
    private static final class Worktree {

        private static final Execution RUN = ContainerSteps.linkedWorktree(
            Profile.CONSUMER.commit("test(qodana): record the inspected sources"), "qodana-profile-worktree"
        ).maven("qodana_worktree", QODANA);
    }
}

package eu.ciechanowiec.airness.it.node;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The Next.js application in a pure TypeScript module whose parent is airness-parent-node, and its builds, run once and
 * in order: the clean Default build, the Extended gates run as the bound executions of the extended profile by their
 * ids, then a report-only run of the same executions after a validate, with a faint paragraph added and the budget
 * lowered. What a later build rewrites is copied aside right after the build the tests read it from.
 */
@UtilityClass
final class NodeNextFixtures {

    private static final String BUILD_GATE = "airness:node-gate@node-gate-build";
    private static final String BUNDLE_GATE = "airness:node-gate@node-gate-bundle";
    private static final String E2E_GATE = "airness:node-gate@node-gate-e2e";
    private static final String EXTENDED = "-Pextended";

    /**
     * The proxy the assets goal seeded into the application, as it stood before the first build.
     *
     * @return its text, or nothing when the goal seeded none
     */
    static Optional<String> proxy() {
        return DefaultBuild.PROXY;
    }

    /**
     * The clean Default build of the conforming application.
     *
     * @return the finished build
     */
    static Execution defaultBuild() {
        return DefaultBuild.BUILT;
    }

    /**
     * The Extended gates of the conforming application, run by their execution ids.
     *
     * @return the finished build
     */
    static Execution extendedBuild() {
        return ExtendedGates.BUILT;
    }

    /**
     * The gate results of the application as the Extended gates left them, at the same relative paths.
     *
     * @return the copy
     */
    static Consumer extendedFiles() {
        return ExtendedGates.FILES;
    }

    /**
     * The report-only run of the build, bundle and end-to-end gates after a validate, with the planted findings.
     *
     * @return the finished build
     */
    static Execution reportBuild() {
        return Report.BUILT;
    }

    private static final class DefaultBuild {

        private static final String POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>

                <parent>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>airness-parent-node</artifactId>
                    <version>@AIRNESS_VERSION@</version>
                </parent>

                <groupId>org.sample</groupId>
                <artifactId>site</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>

                <properties>
                    <airness.package.root>org.sample</airness.package.root>
                </properties>
            </project>
            """;

        private static final Consumer CONSUMER = application();
        private static final Optional<String> PROXY = CONSUMER.read("src/proxy.ts");
        private static final Execution BUILT = CONSUMER.maven("node_next", "clean", "verify");

        @SneakyThrows
        private static Consumer application() {
            Consumer application = Consumer.empty("node-next").copyFrom(Harness.fixture("node-next"), ".")
                .version("package.json");
            NpmRegistry.shared().install(application);
            return application.write("pom.xml", PomEdits.ownMetadata(POM, "site")).initialize()
                .prepare("node_next_assets", "--quiet", "airness:assets-sync").commit(
                    "test(it): create a Next.js application fixture",
                    "The fixture proves the facet gates are bound in the installed node parent."
                );
        }
    }

    private static final class ExtendedGates {

        private static final String RESULTS = "target/airness/node/module/";

        private static final Consumer CONSUMER = DefaultBuild.CONSUMER;
        private static final Execution BUILT = CONSUMER.maven(
            "node_next_extended", EXTENDED, "airness:node-gate@node-gate-npm-sbom", BUILD_GATE, BUNDLE_GATE, E2E_GATE
        );
        private static final Consumer FILES = NodeProjectSteps.copyAside(
            CONSUMER, "node-next-extended", List.of(RESULTS + "npm-sbom.json", RESULTS + "bom.cdx.json")
        );
    }

    /**
     * A faint paragraph and a lowered budget. A header defect would stop the sweep at its own header check first, so
     * the header rule is proven by Vitest.
     */
    private static final class Report {

        private static final String FAINT = "<p style={{ color: '#c8c8c8' }}>Faint</p>\n      <h1>";

        private static final String BUDGET = """
            import json
            import sys

            path = sys.argv[1]
            with open(path, encoding='utf-8') as manifest:
                document = json.load(manifest)
            document['airness']['bundleBudgetBytes'] = 1
            with open(path, 'w', encoding='utf-8') as manifest:
                json.dump(document, manifest, indent=2)
                manifest.write('\\n')
            """;

        private static final Consumer CONSUMER = NodeProjectSteps.python(
            ExtendedGates.CONSUMER.edit("src/app/page.tsx", page -> ConsumerSteps.replaceFirst(page, "<h1>", FAINT)),
            "node_next_budget",
            List.of("-c", BUDGET, ExtendedGates.CONSUMER.directory().resolve("package.json").toString())
        );
        private static final Execution BUILT = CONSUMER.maven(
            "node_next_report", EXTENDED, "-Dairness.enforce=false", "validate", BUILD_GATE, BUNDLE_GATE, E2E_GATE
        );
    }
}

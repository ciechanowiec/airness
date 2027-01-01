package eu.ciechanowiec.airness.it.node;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.JsonText;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.PomEdits;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The pure TypeScript module whose parent is airness-parent-node, which installs {@code @airness/node} from the local
 * registry, and its builds, run once and in order: the clean build of the conforming module, then the report-only
 * build with a defect planted for each gate, then the enforcing build of the same tree. What a later build rewrites
 * is copied aside right after the build the tests read it from.
 */
@UtilityClass
final class NodeLibraryFixtures {

    /**
     * A version of the harness before the one under test.
     */
    static final String EARLIER_VERSION = "0.0.1-earlier";

    private static final String MODULE_RESULTS = "target/airness/node/module";
    private static final String MANIFEST = "package.json";
    private static final String SETTINGS = ".claude/settings.json";

    /**
     * The module, as the clean build left it.
     *
     * @return the module
     */
    static Consumer library() {
        return Clean.CONSUMER;
    }

    /**
     * The clean build of the conforming module.
     *
     * @return the finished build
     */
    static Execution clean() {
        return Clean.BUILT;
    }

    /**
     * The configuration files, the lockfile and the gate results of the module as the clean build left them, at the
     * same relative paths.
     *
     * @return the copy
     */
    static Consumer cleanFiles() {
        return Clean.FILES;
    }

    /**
     * The project file, the manifest, the workspace file, the lockfile and the {@code .npmrc} of the conforming module,
     * copied into a directory of their own for the lock cases.
     *
     * @return the copy
     */
    static Consumer lockCase() {
        return Clean.LOCK_CASE;
    }

    /**
     * The lockfile of the lock cases as it was before the harness version was raised.
     *
     * @return its text, which records {@link #EARLIER_VERSION} of {@code @airness/node}
     */
    static String earlierLock() {
        return lockCase().read("pnpm-lock.yaml").orElseThrow().replace(Harness.version(), EARLIER_VERSION);
    }

    /**
     * Runs the goal that refreshes stale lockfiles, alone.
     *
     * @param project the project it runs in
     * @param id      the name of the run
     * @param ci      the value of the variable {@code CI}
     * @param options further Maven options
     * @return the finished run
     */
    static Execution refreshed(Consumer project, String id, String ci, String... options) {
        return project.maven(
            id, Map.of("CI", ci, "pnpm_config_store_dir", Harness.scratch().resolve(".pnpm-store").toString()),
            Stream.concat(Stream.of(options), Stream.of("airness:harness-registry")).toArray(String[]::new)
        );
    }

    /**
     * The report-only build of the module with a defect planted for each gate.
     *
     * @return the finished build
     */
    static Execution report() {
        return Report.BUILT;
    }

    /**
     * The gate results of the module as the report-only build left them, at the same relative paths.
     *
     * @return the copy
     */
    static Consumer reportFiles() {
        return Report.FILES;
    }

    /**
     * The enforcing build of the module with the planted defects.
     *
     * @return the finished build
     */
    static Execution enforced() {
        return Enforced.BUILT;
    }

    private static final class Clean {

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
                <artifactId>library</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>

                <properties>
                    <airness.package.root>org.sample</airness.package.root>
                </properties>
            </project>
            """;

        private static final Consumer CONSUMER = library();
        private static final Execution BUILT = CONSUMER.maven("node_library", "clean", "verify");
        private static final Consumer FILES = ConsumerSteps.copyAside(
            CONSUMER, "node-library-clean",
            List.of("eslint.config.mjs", "vitest.config.mts", "pnpm-lock.yaml", MODULE_RESULTS)
        );
        private static final Consumer LOCK_CASE = ConsumerSteps.copyAside(
            CONSUMER, "node-lock-refresh", List.of(
                "pom.xml", MANIFEST, "pnpm-workspace.yaml", "pnpm-lock.yaml", ".npmrc"
            )
        );

        @SneakyThrows
        private static Consumer library() {
            Consumer library = Consumer.empty("node-library").copyFrom(Harness.fixture("node-library"), ".")
                .version(MANIFEST);
            NpmRegistry.shared().install(library);
            return library.write("pom.xml", PomEdits.ownMetadata(POM, "library")).initialize()
                .prepare("node_library_assets", "--quiet", "airness:assets-sync").commit(
                    "test(it): create a pure TypeScript module fixture",
                    "The fixture proves the node gates are bound in the installed node parent."
                );
        }
    }

    /**
     * The defects, one per gate. None can mask another, since each gate reads every file and reports them all.
     */
    private static final class Report {

        private static final String WRONG = """
            export const wrong: number = 'text'
            """;

        private static final String FORMATTED = """
            export const formatted: number = 1;
            """;

        private static final String WAIT = """
            export const wait = (): Promise<number> => new Promise((resolve) => resolve(1))
            """;

        private static final String NOISY = """
            // eslint-disable-next-line no-console -- planted for the suppression ceiling
            console.info(1)
            """;

        private static final String DEEP_READ = """
            export { total } from '../total.js'
            """;

        private static final String LEGACY = """
            export const legacy = 1
            """;

        private static final String CYCLE_FIRST = """
            import { second } from './cycle-second.js'

            export const first = (): number => second()
            """;

        private static final String CYCLE_SECOND = """
            import { first } from './cycle-first.js'

            export const second = (): number => first()
            """;

        private static final String LOOSE = """
            export const loose = (value: any): number => value.length
            """;

        // An export only a spec imports fails the production run, while one production code uses passes.
        private static final String REFUND = """
            import { negated } from './amount.js'

            export const refund = (paid: number): number => negated(paid)
            """;

        private static final String AMOUNT_SPEC = """
            import { expect, it } from 'vitest'
            import { doubled } from '@/amount.js'

            it('doubles an amount', () => {
              expect(doubled(2)).toBe(4)
            })
            """;

        // A declared production entry point: shared logic under src that only a script the start script runs reaches.
        private static final String MIGRATE = """
            export const migrate = (version: number): number => version + 1
            """;

        private static final String MIGRATE_SCRIPT = """
            import { migrate } from '@/lib/migrate.js'

            migrate(1)
            """;

        private static final String SITE = """
            a {
              colr: red;
            }
            """;

        private static final String BADGE = """
            export const Badge = (): unknown => <span className="p-4 bg-[#0a7]" />
            """;

        private static final String WRONG_SPEC = """
            import { expect, it } from 'vitest'
            import { total } from '@/total.js'

            it('adds wrongly', () => {
              expect(total(1, 1)).toBe(3)
            })
            """;

        private static final String WORKSPACE = """
            allowBuilds:
              left-pad: true

            minimumReleaseAge: 1440

            minimumReleaseAgeStrict: false

            minimumReleaseAgeExclude:
              - "@airness/node"
            """;

        private static final String DENIAL = """
            {"permissions": {"deny": ["Edit(src/generated/**)"]}}
            """;

        private static final Consumer CONSUMER = planted();
        private static final Execution BUILT = CONSUMER.maven(
            "node_library_report", "verify", "-Dairness.enforce=false"
        );
        private static final Consumer FILES = ConsumerSteps.copyAside(
            CONSUMER, "node-library-report", List.of(MODULE_RESULTS + "/knip.json")
        );

        @SneakyThrows
        private static Consumer planted() {
            Clean.CONSUMER.write("src/wrong.ts", WRONG).write("src/formatted.ts", FORMATTED).write("src/wait.ts", WAIT)
                .copyFrom(Harness.fixture("node/library-defects"), ".").write("src/noisy.ts", NOISY)
                .write("src/deep/read.ts", DEEP_READ).write("src/legacy.js", LEGACY)
                .write("src/cycle-first.ts", CYCLE_FIRST).write("src/cycle-second.ts", CYCLE_SECOND)
                .write("src/loose.ts", LOOSE).write("src/refund.ts", REFUND).write("tests/amount.spec.ts", AMOUNT_SPEC)
                .write("src/lib/migrate.ts", MIGRATE).write("scripts/migrate.ts", MIGRATE_SCRIPT)
                .write("src/site.css", SITE).write("src/badge.tsx", BADGE).write("tests/wrong.spec.ts", WRONG_SPEC)
                .write("pnpm-workspace.yaml", WORKSPACE).write(SETTINGS, DENIAL);
            Clean.CONSUMER.editJson(MANIFEST, Report::defective);
            NpmRegistry.shared().install(Clean.CONSUMER);
            return Clean.CONSUMER;
        }

        // Dependencies off the harness's versions, a main and a Node range the policies refuse, a generator that writes
        // a file nobody committed, and the key productionDeadCode, which the knip gate refuses.
        @SneakyThrows
        private static ObjectNode defective(ObjectNode manifest) {
            manifest.withObjectProperty("devDependencies").put("typescript", "6.0.2").put("tailwindcss", "4.3.3");
            manifest.put("main", "src/refund.ts").putObject("engines").put("node", "<26.0.0");
            manifest.putObject("scripts").put("migrate", "node scripts/migrate.ts")
                .put("start", "pnpm run migrate && node src/refund.ts");
            String settings = Files.readString(Harness.fixture("node/library-settings.json"));
            return manifest.set("airness", JsonText.object(settings));
        }
    }

    /**
     * The enforcing build of the tree the report-only build judged, without the planted edit denial, so the build
     * stops at the first gate of verify.
     */
    private static final class Enforced {

        private static final Consumer CONSUMER = Report.CONSUMER.delete(SETTINGS);
        private static final Execution BUILT = CONSUMER.maven("node_library_enforced", "verify");
    }
}

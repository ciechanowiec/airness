package eu.ciechanowiec.airness.governance.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies which backticked tokens of an instruction file are read as repository paths.
 */
class InstructionReferencesTest {

    @Test
    void readsOnlyFullPathsToConcreteFiles() {
        String markdown = """
            Read `docs/guide.md` and `/scripts/build.sh`, then `src/access/**` and `src/rules/*`.
            Keep `README.md` beside `src/main/java` and run `sh scripts/verify.sh`.
            The schema lives at `https://example.com/schema.json`, and `config/*.yaml` is a glob.
            Generated output goes to `target/site/index.adoc`, and `docs/guide.md` is named twice.
            """;
        assertEquals(
            List.of("docs/guide.md", "scripts/build.sh", "target/site/index.adoc"),
            InstructionReferences.paths(markdown),
            "a bare name, a directory, a glob, a command line and a URL are not paths this reads"
        );
    }

    @Test
    void readsAPathGivenWithATrailingGlobAsTheFileItNames() {
        assertEquals(
            List.of("schema/order.json"), InstructionReferences.paths("See `schema/order.json/**`."),
            "a trailing glob is stripped before the name is judged"
        );
    }

    @Test
    void readsScriptFamiliesAndPnpmRunInvocationsAsNpmScripts() {
        assertEquals(
            List.of("lint:arch", "verify:full", "knip", "build"),
            InstructionReferences.scripts("Run `lint:arch`, `verify:full`, `knip`, `build`, `pnpm run build`.\n"),
            "a backticked token of a script family and a pnpm run name are scripts, a bare word is not"
        );
    }

    @Test
    void readsThePackageAModuleSpecifierStartsWith() {
        assertEquals(
            List.of("@airness/node", "library"),
            List.of(
                InstructionReferences.specifierPackage("@airness/node/tsconfig.json"),
                InstructionReferences.specifierPackage("library/tsconfig.json")
            ),
            "a scoped specifier names its scope and package, an unscoped one its first segment"
        );
    }

    @Test
    void readsTheModuleSpecifierAPathIntoNodeModulesNames() {
        assertEquals(
            List.of(
                Optional.of("next/dist/server/lib/generate-agent-files.js"),
                Optional.of("next/dist/docs/index.md"),
                Optional.of("@scope/tool/config.json"),
                Optional.of("left-pad/index.js"),
                Optional.empty(),
                Optional.empty()
            ),
            Stream.of(
                "node_modules/next/dist/server/lib/generate-agent-files.js",
                "./node_modules/next/dist/docs/index.md",
                "node_modules/@scope/tool/config.json",
                "node_modules/next/../left-pad/index.js",
                "node_modules/next/../../secret.js",
                "src/node_modules/next/index.js"
            ).map(InstructionReferences::installedSpecifier).toList(),
            "a path that starts in node_modules, once normalized, names the specifier below it, and no other does"
        );
    }
}

package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class AirnessNodeTarballTest {

    private static final String BUILD_CACHE = "[.]tsbuildinfo$";

    @Test
    void mvnInstallPutsThePackedAirnessNodeTarballInTheLocalRepository() {
        assertTrue(
            ConsumerSteps.sameContent(AirnessNodePackage.installed(), AirnessNodePackage.packed()),
            "eu/ciechanowiec/airness-node/<version>/airness-node-<version>.tgz is missing or differs from target"
        );
    }

    @Test
    void twoPacksOfTheUnchangedAirnessNodeTreeAreByteIdenticalAndInstalled() {
        assertTrue(
            ConsumerSteps.sameContent(AirnessNodePackage.packed(), AirnessNodePackage.repacked())
                && ConsumerSteps.sameContent(AirnessNodePackage.packed(), AirnessNodePackage.installed()),
            "airness-node/target/repack is missing or differs from the packed or the installed tarball"
        );
    }

    @Test
    void theAirnessNodeTarballPacksItsCompiledEntryPoint() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Run.INSTALLED_ENTRIES, "^package/dist/bin[.]js$"),
            Run.INSTALLED_ENTRIES::toString
        );
    }

    @Test
    void theAirnessNodeTarballPacksNoTypeScriptBuildCache() {
        assertTrue(
            Run.INSTALLED_ENTRIES.isPresent() && !ConsumerSteps.anyLineMatches(Run.INSTALLED_ENTRIES, BUILD_CACHE),
            Run.INSTALLED_ENTRIES::toString
        );
    }

    @Test
    void aTypeScriptBuildCachePlantedInDistributionIsNotPacked() {
        assertTrue(
            Run.PLANTED_ENTRIES.isPresent() && !ConsumerSteps.anyLineMatches(Run.PLANTED_ENTRIES, BUILD_CACHE),
            Run.PACK::toString
        );
    }

    @Test
    void aSourceMapPlantedInDistributionIsNotPacked() {
        assertTrue(
            Run.PLANTED_ENTRIES.isPresent() && !ConsumerSteps.anyLineMatches(Run.PLANTED_ENTRIES, "[.]map$"),
            Run.PACK::toString
        );
    }

    @Test
    void plantedByProductsLeaveThePackByteIdenticalToTheInstalledTarball() {
        assertTrue(
            ConsumerSteps.sameContent(Run.PLANTED_TARBALL, AirnessNodePackage.installed()),
            Run.PLANTED_TARBALL + " is missing or differs from " + AirnessNodePackage.installed()
        );
    }

    /**
     * The entries of the installed tarball, and the pack of the built package copied with a TypeScript build cache
     * and a source map planted in its dist, made with the pinned pnpm once, when the first test reaches them. Every
     * pack the reactor makes starts from an emptied dist, so only this one shows that the files allowlist keeps a
     * by-product out: a files entry that packed all of dist again would list both and change the bytes.
     */
    private static final class Run {

        private static final String EMPTY_JSON = """
            {}
            """;

        private static final Path DESTINATION = Harness.scratch().resolve("airness-node-planted-pack");
        private static final Optional<String> INSTALLED_ENTRIES = listed(
            "airness_node_entries", AirnessNodePackage.installed()
        );
        private static final Consumer PLANTED = planted();
        private static final Execution PACK = Execution.run(
            "airness_node_planted_pack", PLANTED.directory(), Map.of(
                "PATH", NodeProjectSteps.toolchainPath(), "pnpm_config_manage_package_manager_versions", "false"
            ), List.of(Harness.onPath("pnpm").toString(), "pack", "--pack-destination", DESTINATION.toString())
        );
        private static final Path PLANTED_TARBALL = DESTINATION.resolve("airness-node-" + Harness.version() + ".tgz");
        private static final Optional<String> PLANTED_ENTRIES = PACK.status() == 0
            ? listed("airness_node_planted_entries", PLANTED_TARBALL) : Optional.empty();

        private static Consumer planted() {
            Path built = Harness.repository().resolve("airness-node");
            return Consumer.empty("airness-node-planted").copyFrom(built.resolve("package.json"), "package.json")
                .copyFrom(built.resolve("dist"), "dist").copyFrom(built.resolve("configs"), "configs")
                .write("dist/tsconfig.tsbuildinfo", EMPTY_JSON).write("dist/x.js.map", EMPTY_JSON);
        }

        private static Optional<String> listed(String id, Path tarball) {
            return AirnessNodePackage.entries(id, tarball).map(entries -> String.join("\n", entries));
        }
    }
}

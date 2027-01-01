package eu.ciechanowiec.airness.maven.lifecycle;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.asset.AssetCatalogue;
import eu.ciechanowiec.airness.governance.asset.AssetLocation;
import eu.ciechanowiec.airness.governance.asset.AssetPolicy;
import eu.ciechanowiec.airness.governance.asset.Layer;
import eu.ciechanowiec.airness.governance.asset.ManagedAsset;
import eu.ciechanowiec.airness.maven.JarPackaging;
import eu.ciechanowiec.airness.maven.OncePerSession;
import eu.ciechanowiec.airness.maven.Scope;
import eu.ciechanowiec.airness.maven.TreeState;
import eu.ciechanowiec.airness.maven.asset.RepositorySites;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.SessionData;
import org.junit.jupiter.api.Test;

/**
 * Exercises the small support objects that guard Maven-session scope and the shipped manifests.
 */
class HarnessSupportTest {

    @Test
    void readsTheShippedManifestsWithoutAContradictionBetweenLayers() {
        List<ManagedAsset> agents = new AssetCatalogue(HarnessSupportTest.class.getClassLoader())
            .select(AssetLocation.ROOT, EnumSet.allOf(Layer.class))
            .stream()
            .filter(asset -> "AGENTS.md".equals(asset.path()))
            .toList();
        assertEquals(
            List.of(Layer.GENERIC, Layer.JAVA, Layer.NODE),
            agents.stream().map(ManagedAsset::owner).filter(HarnessSupportTest::general).toList(),
            "every general layer contributes its own block to the root instructions, beside those of the stacks"
        );
        assertTrue(agents.stream().allMatch(asset -> asset.policy() == AssetPolicy.SECTION));
    }

    // A layer that refines another is the layer of a stack, whose own registration test holds its files.
    private static boolean general(Layer layer) {
        return Stream.of(Layer.values()).noneMatch(layer::refines);
    }

    @Test
    void refusesAnEmptyJavaSourceScope() {
        assertThrows(IllegalStateException.class, () -> Scope.requireJavaSources(0, "source roots"));
        assertDoesNotThrow(() -> Scope.requireJavaSources(1, "source roots"));
    }

    @Test
    void refusesAnEmptyScopeWhateverTheCheckReads() {
        assertThrows(IllegalStateException.class, () -> Scope.requireRead(0, "files", "exemptions"));
        assertDoesNotThrow(() -> Scope.requireRead(1, "files", "exemptions"));
    }

    @Test
    void namesTheUnitTheCheckReadNoneOf() {
        IllegalStateException refusal = assertThrows(
            IllegalStateException.class, () -> Scope.requireRead(0, "measured classes", "the exclusions")
        );
        String reported = Objects.requireNonNull(refusal.getMessage());
        assertTrue(
            reported.startsWith("No measured classes were read"),
            "a reader of the failure has to know which empty scope they reached: " + reported
        );
    }

    @Test
    void namesEveryPackagingWhoseBuildLeavesAJar() {
        assertTrue(JarPackaging.produced("jar"), "the ordinary case");
        assertTrue(JarPackaging.produced("maven-plugin"), "a plugin is a jar with a descriptor in it");
        assertTrue(JarPackaging.produced("bundle"), "and so is an OSGi bundle");
        assertFalse(
            JarPackaging.produced("pom"),
            "an aggregator packages nothing, so a goal that reads a jar has nothing to read here"
        );
    }

    @Test
    void admitsEachGoalAndScopeOnlyOncePerSession() {
        SessionData data = new DefaultSessionData();
        assertTrue(OncePerSession.firstRun(data, HarnessSupportTest.class, "first"));
        assertFalse(OncePerSession.firstRun(data, HarnessSupportTest.class, "first"));
        assertTrue(OncePerSession.firstRun(data, HarnessSupportTest.class, "second"));
        assertTrue(OncePerSession.firstRun(data, RepositorySites.class, "first"));
        assertTrue(OncePerSession.firstRun(data, HarnessSupportTest.class));
        assertFalse(OncePerSession.firstRun(data, HarnessSupportTest.class));
    }

    @Test
    void comparesImmutableTreeSnapshotsWithinOneSession() {
        SessionData data = new DefaultSessionData();
        assertThrows(IllegalStateException.class, () -> TreeState.unchanged(data, "module", "first"));
        TreeState.snapshot(data, "module", "first");
        assertTrue(TreeState.unchanged(data, "module", "first"));
        assertFalse(TreeState.unchanged(data, "module", "second"));
        TreeState.snapshot(data, "module", "second");
        assertTrue(TreeState.unchanged(data, "module", "second"));
        assertTrue(TreeState.scope(Path.of("pom.xml")).endsWith("pom.xml"));
    }

    @Test
    void comparesTheClosingTreeWithTheFirstSnapshotOfTheSession() {
        SessionData data = new DefaultSessionData();
        TreeState.snapshot(data, "first-module", "start");
        TreeState.snapshot(data, "last-module", "after an earlier module wrote a tracked file");
        assertTrue(TreeState.unchanged(data, "last-module", "after an earlier module wrote a tracked file"));
        assertFalse(
            TreeState.unchanged(
                data, "<first snapshot of the session>", "after an earlier module wrote a tracked file"
            ),
            "the per-module check of the last module misses what an earlier module wrote, and closing does not"
        );
    }

    @Test
    void fingerprintsARealRepositoryThroughSessionData() {
        SessionData data = new DefaultSessionData();
        Path root = repository();
        TreeState.snapshot(data, root, "repository");
        assertTrue(TreeState.unchanged(data, root, "repository"));
        assertTrue(TreeState.unchangedSinceStart(data, root), "the first snapshot of the session is the start");
    }

    private static Path repository() {
        Path current = Path.of("").toAbsolutePath();
        return Stream.of(current, current.getParent())
            .filter(path -> Files.exists(path.resolve("airness-parent/pom.xml")))
            .findFirst()
            .orElseThrow();
    }
}

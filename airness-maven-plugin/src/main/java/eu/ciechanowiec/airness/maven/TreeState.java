package eu.ciechanowiec.airness.maven;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.report.TreeFingerprint;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.eclipse.aether.SessionData;

/**
 * Stores one tree fingerprint per module for exactly one Maven session, and the first one taken in it.
 *
 * <p>Each module snapshots the tree at its own {@code validate}, which in a reactor comes after the modules
 * before it have built. The first snapshot is the tree the invocation started from, and it is the one the
 * closing comparison holds the finished build to.
 */
@UtilityClass
public final class TreeState {

    private static final String KEY = TreeState.class.getName();
    // No module file is named this, so it cannot collide with a module's scope.
    private static final String FIRST = "<first snapshot of the session>";

    /**
     * Records the fingerprint of the working tree under a scope.
     *
     * @param data  the session data
     * @param root  the repository root
     * @param scope the scope the snapshot belongs to
     */
    public static void snapshot(SessionData data, Path root, String scope) {
        snapshot(data, scope, TreeFingerprint.from(root));
    }

    /**
     * Records a tree fingerprint under a scope.
     *
     * @param data        the session data
     * @param scope       the scope the snapshot belongs to
     * @param fingerprint the tree fingerprint
     */
    public static void snapshot(SessionData data, String scope, String fingerprint) {
        store(data, scope, fingerprint);
    }

    /**
     * Whether the tree still matches the first snapshot this session took.
     *
     * @param data session-scoped resolver data
     * @param root the repository root
     * @return whether nothing committable changed since the invocation started
     */
    public static boolean unchangedSinceStart(SessionData data, Path root) {
        return unchanged(data, FIRST, TreeFingerprint.from(root));
    }

    /**
     * Whether the working tree still matches the snapshot of a scope.
     *
     * @param data  the session data
     * @param root  the repository root
     * @param scope the scope of the snapshot
     * @return whether nothing committable changed since the snapshot
     */
    public static boolean unchanged(SessionData data, Path root, String scope) {
        return unchanged(data, scope, TreeFingerprint.from(root));
    }

    /**
     * Whether a tree fingerprint matches the snapshot of a scope.
     *
     * @param data        the session data
     * @param scope       the scope of the snapshot
     * @param fingerprint the tree fingerprint
     * @return whether they match
     */
    public static boolean unchanged(SessionData data, String scope, String fingerprint) {
        String initial = Optional.ofNullable(fingerprints(data).get(scope)).orElseThrow(
            () -> new IllegalStateException("The Airness tree snapshot did not run in this Maven session")
        );
        return initial.equals(fingerprint);
    }

    /**
     * The scope a project's snapshot is kept under: the absolute, normalized path of its project file.
     *
     * @param projectFile the project file
     * @return the scope
     */
    public static String scope(Path projectFile) {
        return projectFile.toAbsolutePath().normalize().toString();
    }

    @Justification("Maven session data is untyped, and this Airness key stores only this immutable map type")
    @SuppressWarnings("unchecked")
    private static Map<String, String> fingerprints(SessionData data) {
        Object stored = data.get(KEY);
        return Optional.ofNullable(stored)
            .map(value -> (Map<String, String>) value)
            .orElseGet(Map::of);
    }

    @Justification("Maven session data is untyped, and this Airness key stores only this immutable map type")
    @SuppressWarnings("unchecked")
    private static void store(SessionData data, String scope, String fingerprint) {
        Lock lock = SessionLock.of(data);
        lock.lock();
        try {
            Object current = data.get(KEY);
            Map<String, String> held = Optional.ofNullable(current)
                .map(value -> (Map<String, String>) value)
                .orElseGet(Map::of);
            Stream<Map.Entry<String, String>> replacement = Stream.concat(
                Stream.of(Map.entry(scope, fingerprint)),
                held.containsKey(FIRST) ? Stream.empty() : Stream.of(Map.entry(FIRST, fingerprint))
            );
            Map<String, String> update = Stream.concat(held.entrySet().stream(), replacement).collect(
                Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, Map.Entry::getValue, (_, second) -> second
                )
            );
            data.set(KEY, update);
        } finally {
            lock.unlock();
        }
    }
}

package eu.ciechanowiec.airness.maven;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.eclipse.aether.SessionData;

/**
 * The modules that have completed in one Maven invocation, and the one claim on closing.
 *
 * <p>Each module records itself as its last execution. Whichever module completes the set, sequentially or
 * as the last of a parallel build, is told so exactly once, and closing runs there. A module that fails never
 * records itself, so a failed build never closes.
 */
@UtilityClass
public final class CompletionSession {

    private static final String KEY = CompletionSession.class.getName();
    private static final String CLOSED = "<closing claimed>";

    /**
     * Records one module as complete.
     *
     * @param data    session-scoped resolver data
     * @param module  the completed module's id
     * @param awaited the ids of every module whose completion closing waits for
     * @return whether this record completed the set, which happens once per session
     */
    public static boolean complete(SessionData data, String module, Collection<String> awaited) {
        return entered(data, KEY, module, awaited);
    }

    /**
     * Records one module as having reached a step that waits for every module of the build, such as a check that
     * reads the output of all of them, apart from completion itself.
     *
     * @param data    session-scoped resolver data
     * @param step    the step, which keeps its own record
     * @param module  the module's id
     * @param awaited the ids of every module the step waits for
     * @return whether this record completed the set, which happens once per session and step
     */
    public static boolean complete(SessionData data, String step, String module, Collection<String> awaited) {
        return entered(data, KEY + ':' + step, module, awaited);
    }

    private static boolean entered(SessionData data, String key, String module, Collection<String> awaited) {
        Lock lock = SessionLock.of(data);
        lock.lock();
        try {
            Set<String> held = data.get(key) instanceof Set<?> stored
                ? stored.stream().map(String.class::cast).collect(Collectors.toUnmodifiableSet()) : Set.of();
            Set<String> completed = Stream.concat(held.stream(), Stream.of(module))
                .collect(Collectors.toUnmodifiableSet());
            boolean closes = !held.contains(CLOSED) && completed.containsAll(awaited);
            Set<String> update = Stream.concat(completed.stream(), closes ? Stream.of(CLOSED) : Stream.empty())
                .collect(Collectors.toUnmodifiableSet());
            data.set(key, update);
            return closes;
        } finally {
            lock.unlock();
        }
    }
}

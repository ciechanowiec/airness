package eu.ciechanowiec.airness.maven;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import lombok.experimental.UtilityClass;
import org.eclipse.aether.SessionData;

/**
 * The locks shared by every Airness plugin realm in a Maven invocation.
 *
 * <p>A module that adds dependencies to the plugin gets another classloader. Static fields and
 * plugin-owned record types cannot carry state between those realms. The session owns each JDK lock under
 * a stable string key, and its atomic initialization makes every realm use the same concurrency boundary.
 */
@UtilityClass
public final class SessionLock {

    /**
     * The lock that guards the short updates of the state the goals share.
     *
     * @param data session-scoped resolver data
     * @return the lock
     */
    static Lock of(SessionData data) {
        return of(data, SessionLock.class);
    }

    /**
     * A lock of one goal's own, for work too long to hold up the goals that share the other lock.
     *
     * @param data session-scoped resolver data
     * @param goal the goal class
     * @return the lock
     */
    public static Lock of(SessionData data, Class<?> goal) {
        return (Lock) data.computeIfAbsent(goal.getName(), ReentrantLock::new);
    }
}

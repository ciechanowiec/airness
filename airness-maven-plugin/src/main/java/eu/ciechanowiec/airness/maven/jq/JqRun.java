package eu.ciechanowiec.airness.maven.jq;

import lombok.experimental.UtilityClass;
import org.eclipse.aether.SessionData;

/**
 * Whether one Maven invocation ran the jq of the toolchain, which the software report then lists as the build tool it
 * is. A repository without a jq module or test never runs it.
 *
 * <p>The record lives in the session data, as a type of the JDK, because a project's modules can load the plugin more
 * than once.
 */
@UtilityClass
public final class JqRun {

    private static final String KEY = JqRun.class.getName();

    /**
     * Records that the build runs jq.
     *
     * @param data session-scoped resolver data
     */
    static void ran(SessionData data) {
        data.set(KEY, true);
    }

    /**
     * Whether the build has run jq so far.
     *
     * @param data session-scoped resolver data
     * @return whether it ran
     */
    public static boolean recorded(SessionData data) {
        return data.get(KEY) instanceof Boolean;
    }
}

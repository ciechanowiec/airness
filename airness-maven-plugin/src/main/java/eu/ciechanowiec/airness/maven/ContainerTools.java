package eu.ciechanowiec.airness.maven;

import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.eclipse.aether.SessionData;

/**
 * The tools one Maven invocation ran as containers, each by the image it ran, which the compliance report lists as the
 * build tools they are.
 *
 * <p>Each goal records a tool when it runs it, so a scanner that found nothing to read is not listed. The record lives
 * in the session data, as text alone, because a project's modules can load the plugin more than once.
 */
@UtilityClass
public final class ContainerTools {

    private static final String KEY = ContainerTools.class.getName();

    /**
     * Records that the build runs an image.
     *
     * @param data  session-scoped resolver data
     * @param image the image, pinned by its digest
     */
    public static void ran(SessionData data, String image) {
        Lock lock = SessionLock.of(data);
        lock.lock();
        try {
            data.set(KEY, Stream.concat(held(data), Stream.of(image)).collect(Collectors.toUnmodifiableSet()));
        } finally {
            lock.unlock();
        }
    }

    /**
     * The images the build has run so far.
     *
     * @param data session-scoped resolver data
     * @return the images, each once, in alphabetical order
     */
    public static List<String> recorded(SessionData data) {
        Lock lock = SessionLock.of(data);
        lock.lock();
        try {
            return held(data).sorted().toList();
        } finally {
            lock.unlock();
        }
    }

    private static Stream<String> held(SessionData data) {
        return data.get(KEY) instanceof Set<?> stored ? stored.stream().map(String.class::cast) : Stream.empty();
    }
}

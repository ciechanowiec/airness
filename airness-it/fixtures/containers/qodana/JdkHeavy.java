package org.sample;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Names fourteen JDK types beside a single collaborator of its own project.
 *
 * <p>No coupling rule counts what this class reaches into java.util and java.time, so the class is
 * held to a budget of one.
 */
public final class JdkHeavy {

    /**
     * Reads every JDK type this fixture is built from.
     *
     * @param format the one collaborator the class names
     * @return a reading of the types above
     */
    public String reading(OutputFormat format) {
        Deque<String> queue = new ArrayDeque<>(List.of(format.name()));
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put(queue.peek(), 1);
        NavigableSet<String> sorted = new TreeSet<>(counts.keySet());
        Set<OutputFormat> formats = EnumSet.of(format);
        Optional<String> first = Optional.of(sorted.getFirst());
        Duration span = Duration.between(Instant.EPOCH, Instant.EPOCH);
        LocalDate day = LocalDate.EPOCH;
        String read = sorted.stream().collect(Collectors.joining(", ", "[", "]"));
        return first.orElse("none")
            + " / " + formats.size()
            + " / " + span.toMillis()
            + " / " + day.getDayOfYear()
            + " / " + read;
    }
}

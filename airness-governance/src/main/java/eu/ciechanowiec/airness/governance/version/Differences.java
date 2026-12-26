package eu.ciechanowiec.airness.governance.version;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * Words a thing named in several versions the same way wherever one is found: each version, with every place that
 * names it, as in {@code postgres differs: 18 in compose.yaml:3, 17 in Dockerfile:1}.
 */
@UtilityClass
public final class Differences {

    /**
     * The line that names every version and its places.
     *
     * @param <T>      what names the versions
     * @param subject  what is named in several versions
     * @param named    everything that names it, in the order to print
     * @param version  the version one of them names
     * @param location where it names it
     * @return the line
     */
    public static <T> String of(
        String subject, Collection<T> named, Function<T, String> version, Function<T, String> location
    ) {
        Map<String, List<String>> places = named.stream().collect(
            Collectors.groupingBy(
                version, LinkedHashMap::new, Collectors.mapping(location, Collectors.toList())
            )
        );
        return subject + " differs: " + places.entrySet().stream()
            .map(entry -> entry.getKey() + " in " + String.join(" and ", entry.getValue()))
            .collect(Collectors.joining(", "));
    }
}

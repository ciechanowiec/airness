package eu.ciechanowiec.airness.errorprone.redundancy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessStreamIsDirectTest {

    private static final String CHECK = AirnessStreamIsDirect.class.getSimpleName();

    @Test
    void reportsAStreamOfAListBuiltOnlyToBeStreamed(@TempDir Path directory) {
        String source = """
            package example;

            import static java.util.Arrays.asList;

            import java.util.Arrays;
            import java.util.List;
            import java.util.stream.Stream;

            final class Streams {
                long count(String[] array) {
                    Stream<String> stream = List.of("a", "b").stream(); /* reported */
                    stream = List.of("a").stream(); /* reported */
                    stream = Arrays.asList("a", "b").stream(); /* reported */
                    stream = asList("a", "b").stream(); /* reported */
                    stream = (List.of("a", "b")).stream(); /* reported */
                    stream = Arrays.asList(array).stream(); /* reported */
                    stream = List.of(array).stream(); /* reported */
                    stream = List.<String>of().stream(); /* reported */
                    return stream.count();
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsAStreamOfAnyOtherCollection(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.ArrayList;
            import java.util.Arrays;
            import java.util.Collections;
            import java.util.List;
            import java.util.Set;
            import java.util.stream.Stream;

            final class Streams {
                long count(List<String> list, String[] array) {
                    Stream<String> stream = list.stream();
                    stream = Set.of("a", "b").stream();
                    stream = new ArrayList<>(List.of("a")).stream();
                    stream = List.copyOf(list).stream();
                    stream = Collections.singletonList("a").stream();
                    stream = List.of("a", "b").parallelStream();
                    stream = Stream.of("a", "b");
                    stream = Arrays.stream(array);
                    return stream.count() + List.of("a").size();
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

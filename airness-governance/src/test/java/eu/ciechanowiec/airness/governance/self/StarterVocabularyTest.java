package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * Every starter lists the name Starter among the words its documents may use.
 *
 * <p>{@code airness:new} writes the name of the application in place of that word in every file, the vocabulary
 * among them. Without the entry, the document lint of a new application takes a name no dictionary holds for a
 * misspelling, and a name the text also uses in lower case for a second form of one term.
 */
class StarterVocabularyTest {

    private static final String NAME = "Starter";

    @Test
    void listsTheNameTheApplicationReplaces() {
        List<Path> starters = starters();
        assertFalse(starters.isEmpty(), "a check that read no starter proves nothing about the starters");
        assertEquals(
            List.of(), starters.stream().filter(starter -> !words(starter).contains(NAME)).toList(),
            "add the line " + NAME + " to .adocent/vocabulary.txt of each of these starters"
        );
    }

    @SneakyThrows
    private static List<Path> starters() {
        try (Stream<Path> entries = Files.list(SelfModules.repository().resolve("airness-starters"))) {
            return entries.filter(starter -> Files.isRegularFile(starter.resolve("pom.xml.fixture"))).sorted().toList();
        }
    }

    @SneakyThrows
    private static List<String> words(Path starter) {
        return Files.readAllLines(starter.resolve(".adocent").resolve("vocabulary.txt"));
    }
}

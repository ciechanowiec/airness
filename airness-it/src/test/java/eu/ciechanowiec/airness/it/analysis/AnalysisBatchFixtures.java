package eu.ciechanowiec.airness.it.analysis;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Files;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The consumer that carries every planted analyzer defect no other one can mask, each in a file of its own and read
 * by a different rule.
 */
@UtilityClass
final class AnalysisBatchFixtures {

    private static final String MAIN = "src/main/java/org/sample/";

    private static final String READING = """
        package org.sample;

        /**
         * Holds a value across several operations to exercise the distance diagnostic.
         */
        final class Reading {

            String before(StringBuilder content) {
                String remembered = content.toString();
                content.append('a');
                content.append('b');
                content.append('c');
                content.append('d');
                return remembered;
            }
        }
        """;

    private static final String JOINED_VALUES = """
        package org.sample;

        import java.util.List;

        /**
         * Joins the supplied values into one readable line.
         */
        final class JoinedValues {

            String read(List<String> values) {
                return String.join(
                    ",", values
                )
                .strip();
            }
        }
        """;

    private static final String CATALOGUE = """
        package org.sample;

        import org.springframework.stereotype.Repository;

        /**
         * A catalogue whose public lookup can be called through a Spring proxy.
         */
        @Repository
        public class Catalogue {

            /**
             * Reads a normalized catalogue key.
             *
             * @param key the requested key
             * @return the normalized key
             */
            public String lookup(String key) {
                return key.strip();
            }
        }
        """;

    private static final String RATIO_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class RatioTest {

            @Test
            void halvesTheValue() {
                assertEquals(0.5f, new Example().value() / 2.0F);
            }
        }
        """;

    /**
     * The consumer whose sources hold every planted defect, made once and shared by the report-only and the
     * enforcing builds.
     *
     * @return the consumer
     */
    static Consumer batch() {
        return Batch.CONSUMER;
    }

    private static final class Batch {

        private static final Consumer CONSUMER = Consumer.copy("analysis-batch")
            .copyFrom(Harness.fixture("analysis/InferredLocal.java"), MAIN + "InferredLocal.java")
            .copyFrom(Harness.fixture("analysis/BlankJustification.java"), MAIN + "BlankJustification.java")
            .copyFrom(Harness.fixture("analysis/FirstScorer.java"), MAIN + "FirstScorer.java")
            .write(MAIN + "SecondScorer.java", secondScorer())
            .write(MAIN + "Reading.java", READING)
            .write(MAIN + "JoinedValues.java", JOINED_VALUES)
            .write(MAIN + "Catalogue.java", CATALOGUE)
            .write("src/test/java/org/sample/RatioTest.java", RATIO_TEST);

        // The second copy of the duplicated block differs from the first by its class name alone.
        @SneakyThrows
        private static String secondScorer() {
            String first = Files.readString(Harness.fixture("analysis/FirstScorer.java"));
            return first.replace("FirstScorer", "SecondScorer");
        }
    }
}

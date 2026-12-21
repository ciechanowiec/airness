package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Every tracked JSON and YAML file parses and gives each key once per object or mapping, the managed files a
// consumer receives included. A tsconfig.json may carry comments and trailing commas, as TypeScript reads them, and
// still may not repeat a key.
@Tag("repository")
@ResourceLock("repository")
class DataFilesTest {

    private static final String DATA_FILES = "airness:data-files";

    private static final String TSCONFIG = """
        {
          // the compiler options
          "compilerOptions": {
            "strict": true,
          },
        }
        """;

    private static final String SETTINGS = """
        {
          "theme": "dark",
          "locale": "en",
          "theme": "light"
        }
        """;

    private static final String APPLICATION = """
        spring:
          datasource:
            url: jdbc:postgresql://localhost/app
            url: jdbc:postgresql://localhost/other
        """;

    @Test
    void theManagedFilesAndACommentedTsconfigPass() {
        assertEquals(0, Run.CONFORMING.status(), Run.CONFORMING::toString);
    }

    @Test
    void theCheckReadTheTrackedJsonAndYaml() {
        assertTrue(
            Run.CONFORMING.matches("Data files read [1-9][0-9]* JSON and YAML file"), Run.CONFORMING::toString
        );
    }

    @Test
    void aRepeatedKeyFailsTheCheck() {
        assertEquals(1, Run.REPEATING.status(), Run.REPEATING::toString);
    }

    @Test
    void aRepeatedJsonKeyNamesTheFileTheLineAndTheKey() {
        assertTrue(
            Run.REPEATING.matches("config/settings[.]json:4: duplicate key \"theme\", first given at line 2"),
            Run.REPEATING::toString
        );
    }

    @Test
    void aRepeatedYamlKeyNamesTheFileTheLineAndTheKey() {
        assertTrue(
            Run.REPEATING.matches(
                "src/main/resources/application[.]yml:4: duplicate key \"url\", first given at line 3"
            ),
            Run.REPEATING::toString
        );
    }

    @Test
    void theCommentedTsconfigStaysClean() {
        assertFalse(Run.REPEATING.matches("tsconfig[.]json:"), Run.REPEATING::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("data-files").write("tsconfig.json", TSCONFIG);
        private static final Execution CONFORMING = CONSUMER.maven("data_files_conforming", DATA_FILES);
        private static final Execution REPEATING = CONSUMER.write("config/settings.json", SETTINGS)
            .write("src/main/resources/application.yml", APPLICATION).maven("data_files_repeating", DATA_FILES);
    }
}

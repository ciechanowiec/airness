package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.CheckstyleRule;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpringTestContextCheckstyleTest {

    private static final String RULE = "AirnessSpringTestSharesTheContext";

    @Test
    void reportsInlinePropertiesOnATestClass(@TempDir Path directory) {
        String source = """
            @SpringBootTest(properties = "feature.mode=strict")
            class StrictTest {
            }
            @SpringBootTest
            @TestPropertySource(properties = "feature.limit=3")
            class LimitTest {
            }
            """;

        assertEquals(2, CheckstyleRule.findings(directory, source, RULE), "each class starts its own context");
    }

    @Test
    void acceptsTheComposedAnnotationTheMessageRecommends(@TempDir Path directory) {
        String source = """
            @Target(ElementType.TYPE)
            @Retention(RetentionPolicy.RUNTIME)
            @SpringBootTest(properties = "feature.mode=strict")
            @TestPropertySource(properties = "feature.limit=3")
            @interface StrictConfiguration {
            }
            @StrictConfiguration
            class StrictTest {
            }
            """;

        assertEquals(0, CheckstyleRule.findings(directory, source, RULE), "the declaration names one shared context");
    }
}

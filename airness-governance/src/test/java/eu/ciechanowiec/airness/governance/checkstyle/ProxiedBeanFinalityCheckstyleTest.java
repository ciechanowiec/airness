package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Fixture;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A bean the Spring container proxies is never asked to be final, and is refused when it is final anyway.
 */
class ProxiedBeanFinalityCheckstyleTest {

    private static final String FINAL_DEMANDED = "RequireFinalClass";
    private static final String FINAL_REFUSED = "AirnessSpringProxiedClassIsNotFinal";
    // Every annotation whose presence makes the container wrap the bean in a subclass. The two rules
    // above are complements and both are read against this one list: an annotation named by only one
    // of them leaves a bean with no shape that passes, reported final and reported not final at once.
    private static final List<String> PROXIED = List.of(
        "Transactional",
        "Cacheable",
        "CachePut",
        "CacheEvict",
        "Retryable",
        "Validated",
        "PreAuthorize",
        "PostAuthorize",
        "Secured"
    );

    @Test
    @SneakyThrows
    void exemptsFromTheFinalClassRuleEveryBeanTheContainerProxies(@TempDir Path directory) {
        List<String> demanded = PROXIED.stream()
            .filter(annotation -> reports(directory, bean(annotation, "", FINAL_DEMANDED), FINAL_DEMANDED))
            .toList();
        assertEquals(List.of(), demanded, "a proxied bean is subclassed, so none may be asked to be final");
    }

    @Test
    @SneakyThrows
    void reportsEveryProxiedBeanThatDeclaresItselfFinalAnyway(@TempDir Path directory) {
        List<String> missed = PROXIED.stream()
            .filter(annotation -> !reports(directory, bean(annotation, "final ", FINAL_REFUSED), FINAL_REFUSED))
            .toList();
        assertEquals(List.of(), missed, "a final proxied bean is one the container cannot subclass at all");
    }

    private static boolean reports(Path directory, Fixture fixture, String rule) {
        return CheckstyleConfigurationTest.inspect(directory, fixture, true).stream().anyMatch(
            finding -> finding.is(rule)
        );
    }

    private static Fixture bean(String annotation, String modifier, String rule) {
        return new Fixture(
            "Guarded.java",
            """
                package example;
                %sclass Guarded {
                    @%s
                    void act() {
                    }
                }
                """.formatted(modifier, annotation),
            rule,
            2
        );
    }
}

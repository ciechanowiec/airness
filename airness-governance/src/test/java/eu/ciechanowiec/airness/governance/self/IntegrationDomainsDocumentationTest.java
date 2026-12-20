package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The root {@code AGENTS.md} names, in backticks, every domain the consumer suite tags a test class with, so a domain
 * added to {@code airness-it} is documented in the same change and an agent changing a rule learns the partial run
 * that diagnoses it.
 */
class IntegrationDomainsDocumentationTest {

    private static final String SUITE = "airness-it/src/test/java/";
    private static final Pattern DOMAIN = Pattern.compile("@Tag\\(\"([a-z0-9-]+)\"\\)");

    @Test
    void namesEveryIntegrationDomain() {
        List<String> domains = domains();
        assertFalse(domains.isEmpty(), "the domain tags of the consumer suite are found");
        String instructions = SelfFiles.read(Path.of("AGENTS.md"));
        assertEquals(
            List.of(),
            domains.stream().filter(domain -> !instructions.contains('`' + domain + '`')).toList(),
            "each consumer suite domain appears, in backticks, in the root AGENTS.md"
        );
    }

    private static List<String> domains() {
        Path root = SelfModules.repository();
        return Repository.trackedFiles(root).stream()
            .filter(file -> root.relativize(file).toString().replace('\\', '/').startsWith(SUITE))
            .flatMap(file -> DOMAIN.matcher(Repository.readText(file).orElse("")).results())
            .map(result -> result.group(1))
            .distinct()
            .sorted()
            .toList();
    }
}

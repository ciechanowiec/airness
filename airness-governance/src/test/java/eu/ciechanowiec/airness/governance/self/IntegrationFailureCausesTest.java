package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every consumer test that expects a build to fail also names why it failed.
 *
 * <p>An exit status alone proves only that something went wrong. A test written to prove that one gate refuses one
 * input would still pass when the build fails for any other reason, such as another preflight, a crashed scanner or
 * an unreachable Docker daemon, so the regression it exists to catch would go unnoticed. A test class of the consumer
 * suite that asserts a nonzero exit status of an execution therefore also asserts, in the same class, a line of that
 * execution's own output: a pattern match, a count, an order, a finding or a line the browser sweep reports. A class
 * is the unit because the suite writes one fixture block as one class, and a cause asserted in another class may
 * describe another execution of the same name.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class IntegrationFailureCausesTest {

    private static final String SUITE = "airness-it/src/test/java/";

    /**
     * An exit status the test asserts of an execution, which it names by a field, a local or a lookup by id.
     */
    private static final Pattern FAILURE = Pattern.compile(
        "assertEquals\\(\\s*(\\d+),\\s*([A-Za-z_][\\w.]*(?:\\(\"[^\"]*\"\\))?)\\.status\\(\\)"
    );

    @Test
    void namesTheCauseOfEveryFailureTheSuiteExpects() {
        Path root = SelfModules.repository();
        List<Path> tests = Repository.trackedFiles(root).stream()
            .filter(file -> relative(root, file).startsWith(SUITE) && file.toString().endsWith("Test.java"))
            .toList();
        List<String> unexplained = new ArrayList<>();
        long failures = 0;
        for (Path file : tests) {
            String text = Repository.readText(file).orElse("");
            failures += FAILURE.matcher(text).results().filter(result -> !"0".equals(result.group(1))).count();
            unexplained.addAll(unexplained(relative(root, file), text));
        }
        assertTrue(failures > 0, "a guard that found no expected failure in the suite read nothing and proves nothing");
        assertEquals(
            List.of(), unexplained,
            "assert a line of the failing execution's output, for example with matches, beside its exit status"
        );
    }

    @Test
    void reportsAFailureAssertedByItsStatusAlone() {
        String suite = """
            class BareTest {
                @Test
                void theGateRefuses() {
                    assertEquals(1, Run.BARE.status(), Run.BARE::toString);
                }
            }
            """;
        assertEquals(List.of("BareTest.java: Run.BARE"), unexplained("BareTest.java", suite));
    }

    @Test
    void acceptsAFailureWhoseOutputIsAsserted() {
        String suite = """
            class NamedTest {
                @Test
                void theGateRefuses() {
                    assertEquals(1, Run.NAMED.status(), Run.NAMED::toString);
                }

                @Test
                void theRefusalIsNamed() {
                    assertTrue(Run.NAMED.matches("ignored build input"), Run.NAMED::toString);
                }

                @Test
                void aCleanControlPasses() {
                    assertEquals(0, Run.PASSING.status(), Run.PASSING::toString);
                }

                @Test
                void aLookedUpBuildFailsForItsReason() {
                    assertEquals(1, Fixtures.execution("looked_up").status());
                    assertTrue(Fixtures.execution("looked_up").count("refused") > 0);
                }

                @Test
                void aSweepFailsOnItsDefect() {
                    assertEquals(1, Defects.RUN.status());
                    assertTrue(BrowserFixtures.reports(Defects.RUN, "[clipped-text] /clipping"));
                }
            }
            """;
        assertEquals(List.of(), unexplained("NamedTest.java", suite));
    }

    @Test
    void readsTheCauseOnlyInsideTheClassThatExpectsTheFailure() {
        String first = """
            class FirstTest {
                @Test
                void theGateRefuses() {
                    assertEquals(1, Run.SHARED.status());
                }
            }
            """;
        String second = """
            class SecondTest {
                @Test
                void anotherRunOfTheSameName() {
                    assertTrue(Run.SHARED.matches("refused"));
                }
            }
            """;
        assertEquals(
            List.of("FirstTest.java: Run.SHARED"),
            Stream.of(unexplained("FirstTest.java", first), unexplained("SecondTest.java", second))
                .flatMap(List::stream).toList()
        );
    }

    @Test
    void doesNotTakeAnAssertionOnAFileForTheCause() {
        String suite = """
            class FileTest {
                @Test
                void theGateRefuses() {
                    assertEquals(1, run.status());
                    assertTrue(consumer.fileMatches("report.txt", "refused"));
                }
            }
            """;
        assertEquals(List.of("FileTest.java: run"), unexplained("FileTest.java", suite));
    }

    private static List<String> unexplained(String path, String text) {
        return FAILURE.matcher(text).results()
            .filter(result -> !"0".equals(result.group(1)))
            .map(result -> result.group(2))
            .distinct()
            .filter(execution -> !caused(text, execution))
            .map(execution -> path + ": " + execution)
            .toList();
    }

    private static boolean caused(String text, String execution) {
        String named = Pattern.quote(execution);
        return Pattern.compile(named + "\\.(?:matches|count|before|findings)\\(|reports\\(\\s*" + named + "\\s*,")
            .matcher(text).find();
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }
}

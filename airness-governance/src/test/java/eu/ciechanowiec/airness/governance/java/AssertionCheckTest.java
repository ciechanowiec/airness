package eu.ciechanowiec.airness.governance.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.BoundedStack;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The assertion check reads the test sources under the roots it is given, counts a test proven when an
 * assertion is reachable from it, and reports an assertion over literals alone separately.
 */
class AssertionCheckTest {

    private static final List<Path> TESTS = List.of(Path.of("src/test/java"));
    private static final int QUOTED_LINES = 400;
    private static final String SOURCE = "src/test/java/sample/SubjectTest.java";
    private static final String UNPROVEN = "reaches no assertion";
    private static final String SETTLED = "literals alone";
    private static final String EXISTENCE_ONLY = "only that values are not null";

    private static final String PRESENCE_ONLY = """
        package sample;

        import static org.hamcrest.MatcherAssert.assertThat;
        import static org.hamcrest.Matchers.is;
        import static org.hamcrest.Matchers.notNullValue;
        import static org.junit.jupiter.api.Assertions.assertAll;
        import static org.junit.jupiter.api.Assertions.assertNotNull;

        import org.assertj.core.api.Assertions;
        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void findsTheRecord() {
                assertNotNull(new Subject().find());
            }

            @Test
            void findsTheRecordWithAMessage() {
                assertNotNull(new Subject().find(), "the record was found");
            }

            @Test
            void findsTheRecordThroughTheQualifiedName() {
                org.junit.jupiter.api.Assertions.assertNotNull(new Subject().find());
            }

            @Test
            void findsTheRecordFluently() {
                Assertions.assertThat(new Subject().find()).isNotNull();
            }

            @Test
            void findsTheDescribedRecordFluently() {
                Assertions.assertThat(new Subject().find()).as("the record").describedAs("found").isNotNull();
            }

            @Test
            void findsTheRecordByAMatcher() {
                assertThat(new Subject().find(), notNullValue());
            }

            @Test
            void findsTheRecordByAWrappedMatcher() {
                assertThat("the record", new Subject().find(), is(notNullValue()));
            }

            @Test
            void findsBothRecords() {
                assertAll(() -> assertNotNull(new Subject().find()), () -> assertNotNull(new Subject().next()));
            }

            @Test
            void findsTheRecordThroughAHelper() {
                checkFound(new Subject());
            }

            @Test
            void findsTheRecordThroughAnAssertingHelper() {
                assertFound(new Subject());
            }

            private void checkFound(Subject subject) {
                assertNotNull(subject.find());
            }

            private void assertFound(Subject subject) {
                assertNotNull(subject.find());
            }
        }
        """;

    private static final String PRESENCE_BESIDE_AN_OUTCOME = """
        package sample;

        import static org.assertj.core.api.Assertions.assertThat;
        import static org.junit.jupiter.api.Assertions.assertEquals;
        import static org.junit.jupiter.api.Assertions.assertNotNull;
        import static org.junit.jupiter.api.Assertions.assertThrows;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void findsTheRecordItWasGiven() {
                Record found = new Subject().find();
                assertNotNull(found);
                assertEquals("alice", found.name());
            }

            @Test
            void findsTheRecordItWasGivenFluently() {
                assertThat(new Subject().find()).isNotNull().extracting(Record::name).isEqualTo("alice");
            }

            @Test
            void findsTheRecordAndJudgesItInAHelper() {
                assertThat(new Subject().find()).isNotNull();
                checkName(new Subject());
            }

            @Test
            void refusesAMissingRecord() {
                assertThrows(IllegalStateException.class, () -> new Subject().require());
            }

            private void checkName(Subject subject) {
                assertEquals("alice", subject.find().name());
            }
        }
        """;

    private static final String PROVEN = """
        package sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void addsTheTwoNumbersGiven() {
                assertEquals(4, new Subject().sum(2, 2));
            }
        }
        """;

    private static final String QUOTING_AN_ASSERTION = """
        package sample;

        import static org.junit.jupiter.api.Assertions.assertTrue;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void namesAnAssertionWithoutMakingOne() {
                assertTrue(new Subject().render().contains("assertEquals(1, 1)"), "the text is the subject");
            }
        }
        """;

    private static final String DRIVEN_ONLY = """
        package sample;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void addsTheTwoNumbersGiven() {
                new Subject().sum(2, 2);
            }
        }
        """;

    private static final String PROVEN_THROUGH_A_HELPER = """
        package sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void addsTheTwoNumbersGiven() {
                thenTheSumIs(4);
            }

            private void thenTheSumIs(int expected) {
                assertEquals(expected, new Subject().sum(2, 2));
            }
        }
        """;

    private static final String COMPARING_TWO_CONSTANTS = """
        package sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void addsTheTwoNumbersGiven() {
                assertEquals(4, 4);
            }
        }
        """;

    private static final String FLUENT_CONSTANTS = """
        package sample;

        import static org.assertj.core.api.Assertions.assertThat;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void holdsTheFlagItWasGiven() {
                assertThat(true).isTrue();
                assertThat(false).as("the flag").isFalse();
                assertThat(null).isNull();
                assertThat("a").isNotNull();
                assertThat("a").isEqualTo("a");
                assertThat(4).isNotEqualTo(5);
            }
        }
        """;

    private static final String FLUENT_PRODUCED = """
        package sample;

        import static org.assertj.core.api.Assertions.assertThat;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void addsTheTwoNumbersGiven() {
                assertThat(new Subject().sum(2, 2)).isEqualTo(4);
                assertThat(new Subject().isEmpty()).as("a fresh subject").isTrue();
            }
        }
        """;

    private static final String TWO_TRY_BLOCKS = """
        package sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void readsTheFile() throws Exception {
                try (var in = new Subject().open()) {
                    assertEquals(4, in.read());
                }
            }

            @Test
            void writesTheFile() throws Exception {
                try (var out = new Subject().open()) {
                    out.write(4);
                }
            }
        }
        """;

    private static final String MESSAGE_FIRST = """
        package sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class SubjectTest {

            @Test
            void addsTheTwoNumbersGiven() {
                assertEquals("the sum is stable", 4, new Subject().sum(2, 2));
            }
        }
        """;

    @Test
    void passesOverATestThatAssertsWhatItProduced() {
        Path root = new GitFixture("assertion-proven").write(SOURCE, PROVEN).root();
        assertTrue(
            Verdicts.clean(new AssertionCheck(root, TESTS).findings()),
            "an assertion over a produced value breaks neither rule"
        );
    }

    @Test
    void reportsATestThatDrivesTheCodeWithoutJudgingIt() {
        Path root = new GitFixture("assertion-driven").write(SOURCE, DRIVEN_ONLY).root();
        List<Findings> findings = new AssertionCheck(root, TESTS).findings();
        assertEquals(1, Verdicts.offences(findings, UNPROVEN).size(), "the test asserts nothing at all");
        assertTrue(
            Verdicts.offences(findings, UNPROVEN).getFirst().contains("addsTheTwoNumbersGiven"),
            "and the report names it, because a line number alone does not say which test to open"
        );
    }

    @Test
    void followsACallIntoAHelperDeclaredBeside() {
        Path root = new GitFixture("assertion-helper").write(SOURCE, PROVEN_THROUGH_A_HELPER).root();
        assertTrue(
            Verdicts.clean(new AssertionCheck(root, TESTS).findings()),
            "an assertion a helper makes is still an assertion the test reaches"
        );
    }

    @Test
    void reportsAnAssertionWhoseOperandsAreBothWrittenOut() {
        Path root = new GitFixture("assertion-settled").write(SOURCE, COMPARING_TWO_CONSTANTS).root();
        List<Findings> findings = new AssertionCheck(root, TESTS).findings();
        assertEquals(0, Verdicts.offences(findings, UNPROVEN).size(), "an assertion was reached");
        assertEquals(1, Verdicts.offences(findings, SETTLED).size(), "but no change to the code can move it");
    }

    @Test
    void reportsEachFluentAssertionWhoseSubjectAndExpectationAreWrittenOut() {
        Path root = new GitFixture("assertion-fluent-settled").write(SOURCE, FLUENT_CONSTANTS).root();
        assertEquals(
            6,
            Verdicts.offences(new AssertionCheck(root, TESTS).findings(), SETTLED).size(),
            "a literal subject with a fixed expectation is settled in the fluent form as in the JUnit one"
        );
    }

    @Test
    void leavesAFluentAssertionOverAProducedSubjectAlone() {
        Path root = new GitFixture("assertion-fluent-produced").write(SOURCE, FLUENT_PRODUCED).root();
        assertTrue(
            Verdicts.clean(new AssertionCheck(root, TESTS).findings()),
            "a subject the code under test produced can move the verdict, whatever the expectation is"
        );
    }

    @Test
    void reportsATestWhoseTryBlockAssertsNothingBesideOneWhoseTryBlockDoes() {
        Path root = new GitFixture("assertion-try-blocks").write(SOURCE, TWO_TRY_BLOCKS).root();
        List<String> offences = Verdicts.offences(new AssertionCheck(root, TESTS).findings(), UNPROVEN);
        assertEquals(1, offences.size(), "only one of the two tests asserts nothing");
        assertTrue(
            offences.getFirst().contains("writesTheFile"),
            "and the assertion inside the other test's try block is not lent to it"
        );
    }

    @Test
    void leavesALiteralMessageBesideAProducedValueAlone() {
        Path root = new GitFixture("assertion-message").write(SOURCE, MESSAGE_FIRST).root();
        assertEquals(
            0,
            Verdicts.offences(new AssertionCheck(root, TESTS).findings(), SETTLED).size(),
            "a message written before the operands is not a second operand"
        );
    }

    @Test
    void reportsEachTestWhoseEveryAssertionAsksOnlyForPresence() {
        Path root = new GitFixture("assertion-presence").write(SOURCE, PRESENCE_ONLY).root();
        List<String> offences = Verdicts.offences(new AssertionCheck(root, TESTS).findings(), EXISTENCE_ONLY);
        assertEquals(
            10,
            offences.size(),
            "JUnit, AssertJ and Hamcrest spellings, grouped or reached through a helper, each pass whatever was found"
        );
        assertTrue(
            offences.stream().anyMatch(offence -> offence.contains("findsTheRecordThroughAnAssertingHelper")),
            "a helper named as an assertion is followed into rather than taken for a judgement by its name"
        );
    }

    @Test
    void leavesAPresenceCheckBesideAnOutcomeAlone() {
        Path root = new GitFixture("assertion-presence-guard").write(SOURCE, PRESENCE_BESIDE_AN_OUTCOME).root();
        assertTrue(
            Verdicts.clean(new AssertionCheck(root, TESTS).findings()),
            "a presence check guarding an assertion that judges the value is the guard it usually is"
        );
    }

    @Test
    void countsTheSourcesItRead() {
        Path root = new GitFixture("assertion-scope").write(SOURCE, PROVEN).root();
        assertEquals(1, new AssertionCheck(root, TESTS).scanned(), "one source lies under the root given");
    }

    @Test
    void reportsAnEmptyScopeRatherThanACleanTree() {
        Path root = new GitFixture("assertion-empty").write(SOURCE, DRIVEN_ONLY).root();
        AssertionCheck check = new AssertionCheck(root, List.of(Path.of("src/test/kotlin")));
        assertEquals(0, check.scanned(), "a root that names nothing read nothing");
        assertTrue(
            Verdicts.clean(check.findings()),
            "and so reports the same verdict as a clean tree, which is why the caller refuses a zero scope"
        );
    }

    @Test
    void readsALongSourceWithoutFollowingItsLengthOntoTheStack() {
        Path root = new GitFixture("assertion-long").write(SOURCE, quotingALongFixture()).root();
        AssertionCheck check = new AssertionCheck(root, TESTS);
        Optional<List<Findings>> findings = BoundedStack.read(check::findings);
        assertTrue(
            findings.isPresent(),
            "a scan that costs stack by the character runs out of it on the longest source it is given"
        );
        assertTrue(
            findings.stream().allMatch(Verdicts::clean),
            "and the source it read holds one test, which asserts what it produced"
        );
    }

    @Test
    void readsAQuotedAssertionAsTextRatherThanAsOneItCouldReport() {
        Path root = new GitFixture("assertion-quoted").write(SOURCE, QUOTING_AN_ASSERTION).root();
        assertTrue(
            Verdicts.clean(new AssertionCheck(root, TESTS).findings()),
            "an assertion quoted inside a one-line literal is text, not an assertion this file makes"
        );
    }

    /*
     * One argument spread over hundreds of lines, which is what a fixture quoting another source looks
     * like once its literals are blanked: a long stretch of text inside an open parenthesis, holding no
     * parenthesis of its own. A reader that walks such a stretch one character per turn of a repeated
     * group spends a stack frame on each of them, so the depth follows the length of the source and the
     * suite fails on whichever file grew last rather than on anything a rule found.
     */
    private static String quotingALongFixture() {
        return """
            package sample;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            import org.junit.jupiter.api.Test;

            class SubjectTest {

                private static final String EXPECTED = normalized(
                    ""
            %s        );

                @Test
                void rendersTheFixtureItQuotes() {
                    assertEquals(EXPECTED, new Subject().render());
                }
            }
            """.formatted("        + \"a line of the source this fixture quotes\"\n".repeat(QUOTED_LINES));
    }
}

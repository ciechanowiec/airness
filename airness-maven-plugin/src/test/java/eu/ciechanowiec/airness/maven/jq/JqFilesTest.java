package eu.ciechanowiec.airness.maven.jq;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The jq on the path compiles each module and runs each test, and a function no test covers is named.
 */
class JqFilesTest {

    private static final String MODULE = "greeting.jq";
    private static final String TESTS = "greeting.jqtest";
    private static final String GREETING = """
        def polite: def title: "Dr. "; title + .;
        def greet($formal):
          if $formal then "Good day, " + (.name | polite) else "Hello, " + .name end;
        """;
    private static final String INFORMAL_TEST = """
        include "greeting"; greet(false)
        {"name":"Ada"}
        "Hello, Ada"
        """;
    private static final String GREETING_TESTS = """
        include "greeting"; greet(true)
        {"name":"Ada"}
        "Good day, Dr. Ada"

        """ + INFORMAL_TEST;

    // More characters than jq reads of one line of a test file.
    private static final int JQ_LINE = 4096;

    private final Path root;

    JqFilesTest(@TempDir Path root) {
        this.root = root;
        FixtureGit.run(root, "init", "--quiet");
    }

    @Test
    void passesARepositoryWithoutJqAndOneWhoseTestsCoverEveryFunction() {
        assertEquals(List.of(), this.offences(), "no jq");
        this.write("filters/greeting.jq", GREETING);
        this.write("tests/filters/greeting.jqtest", GREETING_TESTS);
        assertEquals(List.of(), this.offences(), "covered jq");
    }

    @Test
    void namesEveryFunctionNoTestCovers() {
        this.write(MODULE, GREETING + "def left: nosuch;\n");
        this.write(TESTS, INFORMAL_TEST);
        assertEquals(
            List.of("greeting.jq:1: polite/0", "greeting.jq:1: title/0", "greeting.jq:4: left/0"), this.offences()
        );
    }

    @Test
    void namesEveryFunctionOfAModuleWithoutTests() {
        this.write(MODULE, GREETING);
        assertEquals(
            List.of("greeting.jq:1: polite/0", "greeting.jq:1: title/0", "greeting.jq:2: greet/1"), this.offences()
        );
    }

    @Test
    void judgesEveryModuleBesideTheOthersAsTheyAre() {
        this.write("first.jq", "def first_name: .first;\n");
        this.write("second.jq", "def second_name: .second;\n");
        this.write("first.jqtest", "include \"first\"; first_name\n{\"first\":\"Ada\"}\n\"Ada\"\n");
        assertEquals(List.of("second.jq:1: second_name/0"), this.offences());
    }

    @Test
    void namesATestLineJqCutsInsideACharacter() {
        this.write(MODULE, GREETING);
        this.write(TESTS, INFORMAL_TEST + "\n.\n\"" + "é".repeat(JQ_LINE) + "\"\nnull\n");
        assertTrue(this.offences().getFirst().startsWith("greeting.jqtest: "));
    }

    @Test
    @SneakyThrows
    void leavesNoCopyBehind() {
        String module = this.root.getFileName() + ".jq";
        this.write(module, GREETING);
        this.offences();
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            assertEquals(
                List.of(), files.filter(directory -> directory.getFileName().toString().startsWith("airness-jq-"))
                    .filter(directory -> Files.exists(directory.resolve(module))).toList()
            );
        }
    }

    @Test
    void takesATestThatExpectsAFailureOrNothingForOneThatCovers() {
        this.write(
            "refusal.jq", "def refuse: error(\"no\");\ndef nothing: empty;\ndef stop: \"gone\" | halt_error(5);\n"
        );
        this.write(
            "refusal.jqtest", """
                include "refusal"; try refuse catch "refused"
                null
                "refused"

                include "refusal"; [nothing]
                null
                []

                include "refusal"; stop
                null
                """
        );
        assertEquals(List.of(), this.offences());
    }

    @Test
    void namesWhatJqRejectsInAModule() {
        this.write("broken.jq", "def broken: 1 + ;\n");
        this.write("program.jq", ".name\n");
        List<String> offences = this.offences();
        assertAll(
            () -> assertEquals(2, offences.size(), offences::toString),
            () -> assertTrue(
                offences.getFirst().startsWith("broken.jq: syntax error, unexpected ';' at broken.jq, line 1"),
                offences::toString
            ),
            () -> assertEquals(
                "program.jq: library should only have function definitions, not a main expression", offences.getLast()
            )
        );
    }

    @Test
    void namesATestThatFailsAndAFileThatHoldsNone() {
        this.write(MODULE, GREETING);
        this.write("empty.jqtest", "# no test yet\n");
        this.write(TESTS, GREETING_TESTS.replace("Hello, Ada", "Hi, Ada"));
        List<String> offences = this.offences();
        assertAll(
            () -> assertEquals(2, offences.size(), offences::toString),
            () -> assertEquals("empty.jqtest: holds no test", offences.getFirst()),
            () -> assertTrue(
                offences.getLast().startsWith("greeting.jqtest: Expected \"Hi, Ada\", but got \"Hello, Ada\""),
                offences::toString
            )
        );
    }

    @Test
    void namesEveryConditionAndListedValueNoTestNoticesMissing() {
        this.write(
            "status.jq", """
                def ready:
                  if .state == "done" and .errors == 0 then "yes"
                  elif .state | IN("queued", "running") then "wait"
                  else "no" end;
                """
        );
        this.write(
            "status.jqtest", """
                include "status"; ready
                {"state":"done","errors":0}
                "yes"

                include "status"; ready
                {"state":"queued","errors":0}
                "wait"
                """
        );
        assertEquals(
            List.of(
                "status.jq:2: every test passes without `.errors == 0`",
                "status.jq:3: every test passes with true in place of `.state | IN(\"queued\", \"running\")`",
                "status.jq:3: every test passes without `\"running\"`"
            ),
            offences(JqFiles.of(this.root).conditions())
        );
        assertEquals(List.of(), this.offences(), "a test covers the function all the same");
    }

    @Test
    void asksAboutNoConditionOfAModuleThatServesTests() {
        this.write("src/test/checks.jq", "def whole: has(\"a\") and has(\"b\");\n");
        this.write("src/test/checks.jqtest", "include \"checks\"; whole\n{\"a\":1,\"b\":2}\ntrue\n");
        assertEquals(List.of(), offences(JqFiles.of(this.root).conditions()));
    }

    @Test
    void asksAboutNoConditionWithoutAModuleOrWhileATestFails() {
        assertEquals(List.of(), JqFiles.of(this.root).conditions());
        this.write(MODULE, GREETING);
        this.write(TESTS, INFORMAL_TEST.replace("Hello", "Hi"));
        List<String> offences = offences(JqFiles.of(this.root).conditions());
        assertAll(
            () -> assertEquals(1, offences.size(), offences::toString),
            () -> assertTrue(offences.getFirst().startsWith("greeting.jqtest: "), offences::toString)
        );
    }

    @Test
    void stopsAFilterThatNeverEnds() {
        this.write("endless.jq", "def endless: def again: again; again;\n");
        Path test = this.write("endless.jqtest", "include \"endless\"; endless\nnull\nnull\n");
        try (JqWorkspace workspace = JqWorkspace.of(JqFiles.of(this.root), Duration.ofSeconds(1))) {
            assertEquals(List.of("endless.jqtest: jq did not end within 1 seconds"), workspace.test(test));
        }
    }

    @Test
    @SneakyThrows
    void runsTestsWithoutAModuleAndPassesOverALink() {
        this.write("builtins.jqtest", "length\n[1,2]\n2\n");
        Files.createSymbolicLink(this.root.resolve("linked.jq"), Path.of("builtins.jqtest"));
        assertEquals(List.of(), this.offences());
    }

    @Test
    void refusesTwoModulesOfOneName() {
        this.write("a/greeting.jq", GREETING);
        this.write("b/greeting.jq", GREETING);
        assertEquals(List.of("a/greeting.jq, b/greeting.jq"), this.offences());
    }

    @Test
    void readsImportedDataAndNothingOfTheMachine() {
        this.write("limits.json", "{\"most\": 3}\n");
        this.write("limits.jq", "import \"limits\" as $limits;\ndef most: $limits::limits[0].most;\n");
        this.write(
            "limits.jqtest", """
                include "limits"; most
                null
                3

                env | has("USER") or has("JAVA_HOME")
                null
                false

                0 | localtime | mktime
                null
                0
                """
        );
        assertEquals(List.of(), this.offences());
    }

    @Test
    @SneakyThrows
    void leavesTheWorkingTreeAsItWas() {
        Path module = this.write(MODULE, GREETING);
        this.write(TESTS, GREETING_TESTS);
        this.offences();
        try (Stream<Path> files = Files.list(this.root)) {
            List<String> names = files.map(file -> file.getFileName().toString()).sorted().toList();
            assertAll(
                () -> assertEquals(GREETING, Files.readString(module)),
                () -> assertEquals(List.of(".git", MODULE, TESTS), names)
            );
        }
    }

    private List<String> offences() {
        return offences(JqFiles.of(this.root).findings());
    }

    private static List<String> offences(List<Findings> findings) {
        return findings.stream().map(Findings::offences).flatMap(List::stream).toList();
    }

    @SneakyThrows
    private Path write(String path, String text) {
        Path file = this.root.resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, text);
    }
}

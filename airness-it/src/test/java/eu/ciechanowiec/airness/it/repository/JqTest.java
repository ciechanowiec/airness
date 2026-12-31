package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The jq filters of a consumer are functions of modules that the jq of the toolchain compiles and the consumer's own
// tests cover, and a script carries no program that belongs in a module.
@Tag("repository")
@ResourceLock("repository")
class JqTest {

    private static final String JQ = "airness:jq";
    private static final String MODULE = "filters/greeting.jq";
    private static final String SCRIPT = "greet.sh";

    private static final String GREETING = """
        # Greets the person the input names.
        def greeting: "Hello, " + .name;
        """;

    private static final String TESTS = """
        include "greeting"; greeting
        {"name":"Ada"}
        "Hello, Ada"
        """;

    private static final String CALL = """
        #!/usr/bin/env sh
        jq -L filters 'include "greeting"; greeting' person.json
        """;

    private static final String CARRIED = """
        #!/usr/bin/env sh
        jq '.name
          | ascii_upcase' person.json
        """;

    @Test
    void coveredFiltersPass() {
        assertAll(
            () -> assertEquals(0, Run.CONFORMING.status(), Run.CONFORMING::toString),
            () -> assertTrue(
                Run.CONFORMING.matches("jq read 1 module[(]s[)], 1 test file[(]s[)] and [1-9][0-9]* shell script"),
                Run.CONFORMING::toString
            )
        );
    }

    @Test
    void anUncoveredFunctionAndACarriedProgramFail() {
        assertAll(
            () -> assertEquals(1, Run.BREAKING.status(), Run.BREAKING::toString),
            () -> assertTrue(Run.BREAKING.matches("filters/greeting[.]jq:3: farewell/0"), Run.BREAKING::toString),
            () -> assertFalse(Run.BREAKING.matches("greeting/0"), Run.BREAKING::toString),
            () -> assertTrue(Run.BREAKING.matches("greet[.]sh:2: the jq program spans lines"), Run.BREAKING::toString)
        );
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("jq").write(MODULE, GREETING)
            .write("filters/greeting.jqtest", TESTS).write(SCRIPT, CALL);
        private static final Execution CONFORMING = CONSUMER.maven("jq_conforming", JQ);
        private static final Execution BREAKING = CONSUMER.write(MODULE, GREETING + "def farewell: \"Bye\";\n")
            .write(SCRIPT, CARRIED).maven("jq_breaking", JQ);
    }
}

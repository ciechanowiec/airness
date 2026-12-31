package eu.ciechanowiec.airness.governance.jq;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Each function is found with the body jq gives it, whatever stands in its strings, comments and brackets.
 */
class JqFunctionsTest {

    @Test
    void readsEachFunctionWithItsParametersItsLineAndItsBody() {
        String module = """
            # Greets a person.
            def greeting: "Hello";
            def greet($name; f):
              greeting + " " + ($name | f);
            """;
        assertEquals(List.of("greeting/0@2: \"Hello\"", "greet/2@3: greeting + \" \" + ($name | f)"), read(module));
    }

    @Test
    void endsABodyAtTheSemicolonOfItsOwnDepth() {
        assertAll(
            () -> assertEquals(
                List.of("total/0@1: reduce .[] as $each (0; . + $each) | limit(1; .)"),
                read("def total: reduce .[] as $each (0; . + $each) | limit(1; .);")
            ),
            () -> assertEquals(
                List.of("outer/0@1: def inner(f): [f; 1]; inner(.)", "inner/1@1: [f; 1]"),
                read("def outer: def inner(f): [f; 1]; inner(.);")
            ),
            () -> assertEquals(
                List.of("chosen/0@1: if . then def deep: 1; deep else 2 end", "deep/0@1: 1"),
                read("def chosen: if . then def deep: 1; deep else 2 end;")
            )
        );
    }

    @Test
    void readsNothingOfAStringOrACommentAsCode() {
        assertAll(
            () -> assertEquals(
                List.of("text/0@1: \"; def no: 1; \\\" \\(def yes: \";)\"; yes) (\"", "yes/0@1: \";)\""),
                read("def text: \"; def no: 1; \\\" \\(def yes: \";)\"; yes) (\";"),
                "a string holds a program between its own brackets"
            ),
            () -> assertEquals(
                List.of("noted/0@1: 1 # ; ( \" def no: 1;\n"), read("def noted: 1 # ; ( \" def no: 1;\n;")
            ),
            () -> assertEquals(
                List.of("carried/0@1: 1 # a \\\n; def no: 1;\n"), read("def carried: 1 # a \\\n; def no: 1;\n;"),
                "a backslash carries the comment onto the next line"
            ),
            () -> assertEquals(
                List.of("ended/0@1: 1 # a \\\\\n"), read("def ended: 1 # a \\\\\n;"),
                "an escaped backslash carries nothing"
            ),
            () -> assertEquals(List.of("apart/0@1: 1"), read("def # the name follows\n  apart: 1;"))
        );
    }

    @Test
    void readsNoFunctionWhereTheKeywordNamesAKeyAFieldOrAVariable() {
        assertEquals(List.of(), read(".def, {def: 1, a: 2}, {if, def}, $def, @def, other::def, undef; \"é\" | é"));
    }

    @Test
    void replacesNothingButTheBody() {
        String module = "def one: 1; def two(f): f; # done";
        assertEquals(
            List.of("def one: empty; def two(f): f; # done", "def one: 1; def two(f): empty; # done"),
            JqFunctions.of(module).stream().map(function -> function.replaced(module, "empty")).toList()
        );
    }

    private static List<String> read(String text) {
        return JqFunctions.of(text).stream().map(
            function -> function.signature() + '@' + function.line() + ": "
                + text.substring(function.start(), function.end()).stripLeading()
        ).toList();
    }
}

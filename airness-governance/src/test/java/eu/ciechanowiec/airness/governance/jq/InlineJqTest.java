package eu.ciechanowiec.airness.governance.jq;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A jq program a shell script carries stays there only on one line and without a function, however the script writes
 * it and wherever the command stands.
 */
class InlineJqTest {

    private static final String LINES = ": the jq program spans lines";
    private static final String FUNCTION = ": the jq program defines a function";
    private static final String READ = ": the jq program is read from a file no test covers";

    @Test
    void leavesAProgramOnOneLineInTheScript() {
        assertEquals(
            List.of(),
            problems(
                """
                    version="$(jq --exit-status -r '.version' package.json)"
                    jq -n --arg notes "first
                    second" --argjson list '[1,
                    2]' \\
                      '{notes: $notes, list: $list}' > "a
                    file"
                    jq -L lib 'include "greeting"; greet' <<< '{
                      "name": "Ada"
                    }'
                    jq . <(printf '1\\n2') /dev/stdin
                    jq -Lf . input.json
                    jq -n '$ARGS.positional' --args "one
                    two"
                    gh api runs --jq '.id'
                    require jq "jq is missing.
                    Install it with: brew install jq"
                    grep -q 'a
                    b' notes
                    jq --indent 2 --rawfile a "b
                    c" --library-path lib --slurpfile d 'e
                    f' '.' input.json
                    jq "$filter" "${other:-a}" input.json
                    jq --arg flag -f '.a' input.json
                    jq '.a' --args -- -f
                    sh build.sh jq "a
                    b"
                    command -v jq > /dev/null
                    echo 'jq "a
                    b"'
                    # jq 'a
                    printf '%s\\n' "$(
                      date
                    )" jqs
                    """
            )
        );
    }

    @Test
    void findsAProgramThatSpansLinesInEveryQuotation() {
        assertAll(
            () -> assertEquals(List.of(2 + LINES), problems("set -eu\njq '.a\n  | .b' file.json\n")),
            () -> assertEquals(List.of(1 + LINES), problems("jq \"$filter\n  | .b\" file.json")),
            () -> assertEquals(List.of(1 + LINES), problems("jq \".a \\\n  | .b\"")),
            () -> assertEquals(List.of(1 + LINES), problems("jq $'.a\\n| .b'")),
            () -> assertEquals(List.of(2 + LINES), problems("jq -r \\\n  '.a\n| .b'")),
            () -> assertEquals(List.of(1 + LINES), problems("jq -n --args '.a\n| .b' one")),
            () -> assertEquals(List.of(1 + LINES), problems("jq $options '.a\n| .b'"))
        );
    }

    @Test
    void findsAProgramThatDefinesAFunctionOnOneLine() {
        assertAll(
            () -> assertEquals(List.of(1 + FUNCTION), problems("jq 'def twice: . * 2; twice'")),
            () -> assertEquals(List.of(1 + FUNCTION), problems("jq \"def add(\\$x): . + \\$x; add($n)\"")),
            () -> assertEquals(List.of(), problems("jq '{def: 1} | .def'"))
        );
    }

    @Test
    void findsAProgramJqReadsFromAFileOrAStream() {
        assertAll(
            () -> assertEquals(List.of(1 + READ), problems("jq -f /dev/stdin a.json <<'END'\n.a\nEND\n")),
            () -> assertEquals(List.of(1 + READ), problems("jq --from-file /dev/fd/3 3<<END\n.a\nEND\n")),
            () -> assertEquals(List.of(1 + READ), problems("jq -nrf <(printf .a)")),
            () -> assertEquals(List.of(1 + READ), problems("jq -rf filters/program.txt input.json"))
        );
    }

    @Test
    void findsTheCommandWhereverItStands() {
        String program = "jq '.a\n| .b'";
        assertAll(
            Stream.of(
                "/usr/bin/" + program, "LC_ALL=C " + program, "if ! " + program + "; then exit; fi",
                "cat a | " + program, "a=\"$(" + program + ")\"", "a=`" + program + "`", "(" + program + ")",
                "{ " + program + "; }", "cat <(" + program + ")", "a=\"${b:-$(" + program + ")}\"",
                "((a << 2)); b=$((1 << (2 + 3))); " + program, "echo a 2>&1 &>b; " + program,
                "xargs -0 " + program, "sudo -u app " + program, "sh .airness/toolchain.sh run " + program,
                "devcontainer exec --workspace-folder . " + program,
                "ssh host " + program, "kubectl exec pod -- " + program,
                ".airness/toolchain.sh run " + program, "npx @devcontainers/cli@0.93.0 exec " + program, "until "
                    + program + "; do :; done",
                "docker run --rm ghcr.io/jqlang/jq:1.8.2 '.a\n| .b'", "a=$(( $(" + program + ") + (1) ))",
                "(( a += $(" + program + ") ))", "function a { " + program + "; }",
                "echo a &>> b 3<> c >| d; " + program, "echo ${a:-'}'}; " + program,
                "gh pr view 1 -q '.a\n| .b'", "gh api runs --jq '.a\n| .b'", "gh api runs --jq='.a\n| .b'"
            ).map(script -> () -> assertEquals(List.of(1 + LINES), problems(script), script))
        );
    }

    @Test
    void followsAVariableToWhatTheScriptAssignsToIt() {
        assertAll(
            () -> assertEquals(
                List.of(2 + LINES), problems(
                    "set -eu\nlocal filter='.a\n| .b'\njq \"${filter}\" a.json\njq $filter b\n"
                ),
                "the program stands where it is assigned"
            ),
            () -> assertEquals(
                List.of(1 + FUNCTION), problems("filter='def a: 1; a'\nfilter='.b'\ngh api runs --jq \"$filter\"\n")
            ),
            () -> assertEquals(
                List.of(), problems("notes='a\nb'\njq -n --arg notes \"$notes\" '$notes'\n"),
                "a jq variable may share the name"
            ),
            () -> assertEquals(
                List.of(), problems(
                    "note='a\nb'\njq --arg note \"$note\" '{note: $note}'\nfilter='.a'\njq \"$filter\"\n"
                )
            )
        );
    }

    @Test
    void readsPastACaseAndAHereDocument() {
        assertAll(
            () -> assertEquals(
                List.of(3 + LINES),
                problems("a=$(case $1 in\n  one) echo 1 ;;\n  (*) jq '.a\n| .b' ;;\nesac)\n")
            ),
            () -> assertEquals(
                List.of(4 + LINES), problems("cat <<END\r\n'\r\nEND\r\njq '.a\n| .b'\r\n"), "CRLF line ends"
            ),
            () -> assertEquals(
                List.of(4 + LINES), problems("cat <<-END\n\tit's \"\n\tEND\njq '.a\n| .b'\n")
            ),
            () -> assertEquals(
                List.of(3 + LINES), problems("cat <<END\n\n\\$ $(jq '.a\n| .b')\nEND\n"),
                "the shell runs a substitution in the body"
            ),
            () -> assertEquals(
                List.of(), problems("cat <<\"END\"\n$(jq '.a\n| .b')\nEND\n"), "a quoted delimiter runs nothing"
            )
        );
    }

    @Test
    void readsAScriptThatDoesNotParseToItsEnd() {
        assertAll(
            Stream.of("jq '.a", "jq \"$(", "a=${b", "cat <<", "cat <<END\n", ")", "a=`", "jq \\", "$'", "\f")
                .map(script -> () -> assertEquals(List.of(), problems(script), script))
        );
    }

    private static List<String> problems(String script) {
        return InlineJq.problems(script).stream().map(problem -> problem.line() + ": " + problem.value()).toList();
    }
}

package eu.ciechanowiec.airness.errorprone.process;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AirnessCommandArgumentsAreSeparateTest {

    private static final String CHECK = AirnessCommandArgumentsAreSeparate.class.getSimpleName();

    @ParameterizedTest
    @ValueSource(
        strings = {
            "new ProcessBuilder(\"git clone \" + url)",
            "new ProcessBuilder((\"git clone \" + url))",
            "new ProcessBuilder(String.format(\"git clone %s\", url))",
            "new ProcessBuilder(\"git clone %s\".formatted(url))",
            "new ProcessBuilder(String.join(\" \", \"git\", url))",
            "new ProcessBuilder(List.of(\"git clone \" + url))",
            "new ProcessBuilder(Arrays.asList(\"git \" + verb + \" \" + url))",
            "new ProcessBuilder().command(\"git clone \" + url)",
            "new ProcessBuilder().command(List.of(\"git clone \" + url))",
            "Runtime.getRuntime().exec(new String[] {\"git clone \" + url})",
            "Runtime.getRuntime().exec(new String[] {\"git clone \" + url}, null)"
        }
    )
    void reportsACommandLineBuiltFromValues(String command, @TempDir Path directory) {
        assertEquals(List.of(13L), ErrorProneRule.findings(directory, CHECK, launching(command)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "new ProcessBuilder(\"sh\", \"-c\", \"rm -r \" + url)",
            "new ProcessBuilder(\"/bin/bash\", \"-c\", \"ls \" + url)",
            "new ProcessBuilder(\"sh\", \"-ec\", \"ls \" + url)",
            "new ProcessBuilder(\"cmd.exe\", \"/c\", \"dir \" + url)",
            "new ProcessBuilder(\"pwsh\", \"-Command\", \"Get-Item \" + url)",
            "new ProcessBuilder(\"sh\", \"-c\", verb + url)",
            "new ProcessBuilder(\"sh\", \"-c\", \"ls %s\".formatted(url))",
            "new ProcessBuilder(List.of(\"bash\", \"-c\", String.format(\"ls %s\", url)))",
            "new ProcessBuilder().command(\"docker\", \"run\", \"sh\", \"-c\", \"ls \" + url)",
            "Runtime.getRuntime().exec(new String[] {\"sh\", \"-c\", \"ls \" + url})",
            "new ProcessBuilder(\"sh\", \"-c\", String.join(\";\", verb, url))"
        }
    )
    void reportsAShellScriptBuiltFromValues(String command, @TempDir Path directory) {
        assertEquals(List.of(13L), ErrorProneRule.findings(directory, CHECK, launching(command)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "new ProcessBuilder(\"git\", \"clone\", url)",
            "new ProcessBuilder(List.of(\"git\", \"clone\", url))",
            "new ProcessBuilder(home + \"/bin/tool\")",
            "new ProcessBuilder(\"git clone \" + CONSTANT)",
            "new ProcessBuilder(\"git\", \"clone \" + url)",
            "new ProcessBuilder(\"sh\", \"-c\", \"ls \\\"$1\\\"\", \"sh\", url)",
            "new ProcessBuilder(\"sh\", \"-c\", script)",
            "new ProcessBuilder(\"git\", \"-c\", \"user.name=\" + url)",
            "new ProcessBuilder(command)",
            "new ProcessBuilder(arguments)",
            "new ProcessBuilder().command(command)",
            "Runtime.getRuntime().exec(arguments)",
            "new ProcessBuilder(String.format(pattern, url))",
            "new ProcessBuilder(\"git\").command()",
            "new ProcessBuilder(\"sh\", \"-c\", \"ls \" + CONSTANT)",
            "new ProcessBuilder(\"-c\", \"ls \" + url)",
            "new ProcessBuilder(\"sh\", \"-x\", \"ls \" + url)",
            "new ProcessBuilder(url.strip())",
            "new ProcessBuilder(List.copyOf(command))",
            "new ProcessBuilder(new String[0])",
            "new ProcessBuilder(\"git clone \".concat(url))",
            "new StringBuilder(\"git clone \" + url)"
        }
    )
    void acceptsSeparateArgumentsAndCommandsItCannotSee(String command, @TempDir Path directory) {
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, launching(command)));
    }

    @Test
    void leavesTheDeprecatedSingleStringFormToTheCompiler(@TempDir Path directory) {
        String command = "Runtime.getRuntime().exec(\"git clone \" + url)";
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, launching(command)));
    }

    @Test
    void reportsACommandLineWhoseValueIsComputed(@TempDir Path directory) {
        String command = "new ProcessBuilder(\"sleep \" + (url.length() - 1))";
        assertEquals(List.of(13L), ErrorProneRule.findings(directory, CHECK, launching(command)));
    }

    private static String launching(String command) {
        return """
            package example;

            import java.util.Arrays;
            import java.util.List;

            class Launcher {
                private static final String CONSTANT = "repository";

                Object launch(
                    String url, String verb, String home, String script, List<String> command, String[] arguments,
                    String pattern
                ) throws Exception {
                    return %s;
                }
            }
            """.formatted(command);
    }
}

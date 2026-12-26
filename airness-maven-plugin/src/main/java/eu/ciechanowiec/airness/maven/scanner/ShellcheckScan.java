package eu.ciechanowiec.airness.maven.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * ShellCheck's compatible default and optional checks, with no ambient configuration.
 */
@UtilityClass
final class ShellcheckScan {

    private static final List<String> OPTIONAL = List.of(
        "add-default-case", "avoid-negated-conditions", "avoid-nullary-conditions",
        "check-extra-masked-returns", "check-set-e-suppressed", "deprecate-which",
        "quote-safe-variables", "require-double-brackets", "require-double-equals", "require-variable-braces",
        "useless-use-of-cat"
    );

    // The rules actionlint leaves out for the script of a workflow step.
    private static final List<String> SUPPLIED = List.of(
        "SC1091", "SC2043", "SC2050", "SC2153", "SC2154", "SC2157", "SC2194"
    );

    static List<String> options() {
        return List.of(
            "--norc", "--format=json1", "--severity=style", "--external-sources", "--check-sourced",
            "--source-path=" + MountProbe.INPUT, "--source-path=SCRIPTDIR",
            "--enable=" + String.join(",", OPTIONAL), "--"
        );
    }

    /**
     * The options for the script of a pipeline step, which are the ones actionlint gives the script of a workflow
     * step: every default check in Bash, without the optional ones, and without the rules that misread a script whose
     * variables and constants the CI system supplies.
     *
     * @return the options, before the scripts
     */
    static List<String> inlineOptions() {
        return List.of(
            "--norc", "--format=json1", "--severity=style", "--shell=bash",
            "--exclude=" + String.join(",", SUPPLIED), "--"
        );
    }

    /**
     * The findings on the scripts of the repository, each named by its path in the repository rather than in the
     * container.
     *
     * @param report the report ShellCheck wrote
     * @return one line per finding
     * @throws IOException when the report cannot be read or a finding in it is incomplete
     */
    static List<String> read(Path report) throws IOException {
        Path mounted = report.getFileSystem().getPath(MountProbe.INPUT);
        return comments(report).stream().map(
            comment -> "%s:%d SC%d: %s".formatted(
                repositoryPath(mounted, comment.file()), comment.line(), comment.code(), comment.message()
            )
        ).distinct().toList();
    }

    // ShellCheck names a sourced file by the path it found it under, such as /input/scripts/../lib/log.sh.
    private static Path repositoryPath(Path mounted, String file) {
        return mounted.relativize(mounted.resolve(file).normalize());
    }

    static List<Comment> comments(Path report) throws IOException {
        JsonNode root = ScannerJson.read(report);
        List<Comment> comments = new ArrayList<>();
        for (JsonNode comment : ScannerJson.array(root, "comments")) {
            String file = ScannerJson.text(comment, "file");
            String message = ScannerJson.text(comment, "message");
            JsonNode code = comment.path("code");
            JsonNode line = comment.path("line");
            if (!code.isIntegralNumber() || !line.isIntegralNumber()) {
                throw new IOException("ShellCheck finding has no rule or location: " + report);
            }
            comments.add(new Comment(file, line.asInt(), code.asInt(), message));
        }
        return List.copyOf(comments);
    }

    /**
     * One finding of ShellCheck.
     *
     * @param file    the script as it was named to ShellCheck
     * @param line    the line of the script
     * @param code    the number of the rule
     * @param message what is wrong
     */
    record Comment(String file, int line, int code, String message) {
    }
}

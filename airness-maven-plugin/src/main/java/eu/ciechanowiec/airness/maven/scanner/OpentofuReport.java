package eu.ciechanowiec.airness.maven.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Reads what OpenTofu printed into findings, each naming the file and, where OpenTofu gives one, the line.
 */
@UtilityClass
final class OpentofuReport {

    static final int UNFORMATTED = 3;
    private static final int PARSE_FAILURE = 2;
    private static final Pattern ERROR = Pattern.compile("(?m)^Error: ");
    private static final Pattern LOCATION = Pattern.compile("(?m)^\\s+on (\\S+) line (\\d+)");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    /**
     * The findings of the formatting check.
     *
     * @param exit   the exit code of {@code tofu fmt -check}
     * @param listed its standard output, one unformatted file per line
     * @param log    its standard error
     * @return one finding per unformatted file, or per error that kept the files from being read
     * @throws IOException when the exit code disagrees with the output
     */
    static List<String> format(int exit, String listed, String log) throws IOException {
        List<String> files = listed.lines().map(String::strip).filter(Predicate.not(String::isEmpty))
            .map(file -> file + ": not in the canonical OpenTofu format; run tofu fmt").toList();
        List<String> errors = errors(Path.of(""), log);
        if (agrees(exit, files.isEmpty(), errors.isEmpty())) {
            return exit == PARSE_FAILURE ? errors : files;
        }
        throw new IOException("tofu fmt exit " + exit + " disagrees with what it printed");
    }

    /**
     * The errors OpenTofu printed in its human-readable form, each with the location it names.
     *
     * @param module the module the command ran in, relative to the repository root
     * @param log    what the command printed
     * @return one finding per error
     */
    static List<String> errors(Path module, String log) {
        return ERROR.splitAsStream(log).skip(1).map(block -> error(module, block)).toList();
    }

    /**
     * Every diagnostic of {@code tofu validate -json}, warnings included.
     *
     * @param module the root module validated, relative to the repository root
     * @param exit   the exit code of the command
     * @param report its standard output
     * @return one finding per diagnostic
     * @throws IOException when the report is malformed or disagrees with the exit code
     */
    static List<String> diagnostics(Path module, int exit, Path report) throws IOException {
        JsonNode root = ScannerJson.read(report);
        JsonNode valid = root.path("valid");
        if (!valid.isBoolean() || exit != (valid.asBoolean() ? 0 : 1)) {
            throw new IOException("tofu validate exit " + exit + " disagrees with its report at " + report);
        }
        List<String> findings = new ArrayList<>();
        for (JsonNode diagnostic : ScannerJson.array(root, "diagnostics")) {
            findings.add(diagnostic(module, diagnostic));
        }
        return List.copyOf(findings);
    }

    // Whether the exit code of tofu fmt -check says what its output does: 3 lists files, 2 prints parse errors.
    private static boolean agrees(int exit, boolean formatted, boolean parsed) {
        return switch (exit) {
            case 0 -> formatted && parsed;
            case UNFORMATTED -> !formatted;
            case PARSE_FAILURE -> !parsed;
            default -> false;
        };
    }

    // One error block: its summary line, and the location it names when it names one.
    private static String error(Path module, String block) {
        String summary = block.lines().findFirst().orElse("").strip();
        Matcher location = LOCATION.matcher(block);
        String where = location.find() ? place(module, location.group(1)) + ':' + location.group(2) : module.toString();
        return where.isEmpty() ? summary : where + ": " + summary;
    }

    /**
     * One diagnostic of a command run with {@code -json}.
     *
     * @param module     the module the command ran in, relative to the repository root
     * @param diagnostic the diagnostic
     * @return its place, severity, summary and detail
     * @throws IOException when it lacks a severity or a summary
     */
    static String diagnostic(Path module, JsonNode diagnostic) throws IOException {
        String detail = SPACE.matcher(diagnostic.path("detail").asText("")).replaceAll(" ").strip();
        JsonNode range = diagnostic.path("range");
        String where = range.path("filename").isTextual()
            ? place(module, range.path("filename").asText()) + ':' + range.path("start").path("line").asInt()
            : module.toString();
        String finding = where + ": " + ScannerJson.text(diagnostic, "severity") + ": "
            + ScannerJson.text(diagnostic, "summary");
        return detail.isEmpty() ? finding : finding + ": " + detail;
    }

    private static String place(Path module, String file) {
        return module.resolve(file).toString();
    }
}

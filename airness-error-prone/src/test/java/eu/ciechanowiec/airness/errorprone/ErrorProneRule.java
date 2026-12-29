package eu.ciechanowiec.airness.errorprone;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import lombok.experimental.UtilityClass;

/**
 * Compiles fixture sources with one Airness check enabled and reports the lines it flagged.
 */
@UtilityClass
public final class ErrorProneRule {

    /**
     * The keyword a fixture inherits through, kept out of the fixture's own text, because the repository's
     * text rule on inheritance reads a fixture's class declaration as one of this repository's own classes.
     */
    public static final String EXTENDS = "extends";

    /**
     * What a fixture writes at the end of a line it expects the check to flag.
     */
    static final String REPORTED = "/* reported */";

    private static final String MARKER = Pattern.quote(REPORTED);
    private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+);", Pattern.MULTILINE);
    private static final Pattern TYPE = Pattern.compile(
        "(?:^|[;}\\s])(?:public\\s+|final\\s+|abstract\\s+)*(?:class|interface|enum|record|@interface)\\s+(\\w+)"
    );

    public static List<Long> findings(Path directory, String check, String... sources) {
        return findingsIn(directory, check, "main", sources);
    }

    public static List<Long> findingsIn(Path directory, String check, String scope, String... sources) {
        return diagnostics(directory, check, scope, sources).stream().map(Diagnostic::getLineNumber).toList();
    }

    /**
     * The lines a check flags in the first source alone, the others being the library it is compiled against,
     * which may itself use what the check reports.
     *
     * @param directory where the sources are written and compiled
     * @param check     the check to enable
     * @param scope     the source set every source is written to, such as {@code main} or {@code test}
     * @param sources   the source to judge, followed by its library
     * @return the one-based line numbers of the first source the check flagged, in order
     */
    public static List<Long> findingsInFirst(Path directory, String check, String scope, String... sources) {
        String judged = write(directory, scope, sources[0]).toUri().getPath();
        return diagnostics(directory, check, scope, sources).stream()
            .filter(diagnostic -> judged.equals(diagnostic.getSource().toUri().getPath()))
            .map(Diagnostic::getLineNumber)
            .toList();
    }

    private static List<Diagnostic<? extends JavaFileObject>> diagnostics(
        Path directory, String check, String scope, String... sources
    ) {
        List<Path> files = Arrays.stream(sources).map(source -> write(directory, scope, source)).toList();
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            List<String> options = List.of(
                "-XDcompilePolicy=simple",
                "--should-stop=ifError=FLOW",
                "-proc:none",
                "-processorpath", System.getProperty("java.class.path"),
                "-d", Files.createDirectories(directory.resolve("classes")).toString(),
                "-cp", System.getProperty("java.class.path"),
                "-Xplugin:ErrorProne -XepDisableAllChecks -Xep:" + check + ":ERROR"
            );
            compiler.getTask(
                new StringWriter(), manager, diagnostics, options, null, manager.getJavaFileObjectsFromPaths(files)
            ).call();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        List<Diagnostic<? extends JavaFileObject>> reported = diagnostics.getDiagnostics();
        List<String> foreign = reported.stream()
            .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
            .map(diagnostic -> diagnostic.getMessage(Locale.ROOT))
            .filter(message -> !message.startsWith("[" + check + "]"))
            .toList();
        if (!foreign.isEmpty()) {
            throw new IllegalStateException("The fixture does not compile: " + foreign);
        }
        return reported.stream()
            .filter(diagnostic -> diagnostic.getMessage(Locale.ROOT).startsWith("[" + check + "]"))
            .toList();
    }

    /**
     * The lines of a fixture a check is expected to flag, one entry for each {@code REPORTED} marker a line
     * carries, so a line expected to be flagged twice carries it twice.
     *
     * @param source the fixture
     * @return the one-based line numbers, in order
     */
    public static List<Long> marked(String source) {
        List<String> lines = source.lines().toList();
        return IntStream.range(0, lines.size()).boxed()
            .flatMap(index -> Collections.nCopies(lines.get(index).split(MARKER, -1).length - 1, index + 1L).stream())
            .toList();
    }

    static Path write(Path directory, String scope, String source) {
        Matcher packageName = PACKAGE.matcher(source);
        Matcher type = TYPE.matcher(source);
        if (!type.find()) {
            throw new IllegalArgumentException("A fixture declares no type: " + source);
        }
        String folder = packageName.find() ? packageName.group(1).replace('.', '/') : "";
        try {
            Path file = Files.createDirectories(directory.resolve("src").resolve(scope).resolve("java").resolve(folder))
                .resolve(type.group(1) + ".java");
            return Files.writeString(file, source);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}

package eu.ciechanowiec.airness.governance.java;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import lombok.experimental.UtilityClass;

/**
 * Parses Java source through the JDK without loading application classes.
 */
@UtilityClass
public final class JavaParsing {

    /**
     * Parses one source and hands the tree to a reading while the compiler that built it is still open.
     *
     * <p>A source that does not parse fails after the reading, naming each error by its line, because a
     * rule reading a broken tree would report on code the compiler never accepted.
     *
     * @param <T>     what the reading returns
     * @param path    the source's path, which a failure names
     * @param content the source text
     * @param purpose what the reading looks for, which a failure names
     * @param reading what to take from the parsed unit and the source positions of its trees
     * @return what the reading returned
     * @throws IllegalArgumentException when the source does not parse
     * @throws UncheckedIOException     when the compiler cannot be closed
     */
    public static <T> T parsed(
        Path path, CharSequence content, String purpose, BiFunction<CompilationUnitTree, SourcePositions, T> reading
    ) {
        JavaCompiler compiler = Optional.ofNullable(ToolProvider.getSystemJavaCompiler()).orElseThrow();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (
            StandardJavaFileManager files = compiler.getStandardFileManager(
                diagnostics, Locale.ROOT, StandardCharsets.UTF_8
            )
        ) {
            JavaFileObject source = SimpleJavaFileObject.forSource(path.toUri(), content.toString());
            JavacTask task = (JavacTask) compiler.getTask(
                new StringWriter(), files, diagnostics, List.of("-proc:none"), List.of(), List.of(source)
            );
            CompilationUnitTree unit = task.parse().iterator().next();
            T read = reading.apply(unit, Trees.instance(task).getSourcePositions());
            Map<Diagnostic.Kind, List<String>> reported = diagnostics.getDiagnostics().stream().collect(
                Collectors.groupingBy(
                    Diagnostic::getKind,
                    Collectors.mapping(
                        diagnostic -> "line " + diagnostic.getLineNumber() + ": " + diagnostic.getMessage(Locale.ROOT),
                        Collectors.toList()
                    )
                )
            );
            List<String> errors = reported.getOrDefault(Diagnostic.Kind.ERROR, List.of());
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException(path + ": cannot read " + purpose + ": " + errors);
            }
            return read;
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + purpose + " in " + path, exception);
        }
    }
}

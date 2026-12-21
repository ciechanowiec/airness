package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Findings;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import lombok.SneakyThrows;

/**
 * One fixture build compiled for real, and the verdict of the project structure check over it.
 *
 * <p>The production classes are compiled first, the test classes against them, and a framework's annotation and a
 * library's class apart on the class path, so each is outside the build the way a dependency is.
 */
final class StructureBuild {

    private static final Map<String, String> FRAMEWORK = Map.of(
        "org/springframework/stereotype/Component.java", """
            package org.springframework.stereotype;
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
            public @interface Component {
            }
            """,
        "org/example/library/Marked.java", """
            package org.example.library;
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
            @java.lang.annotation.Target(java.lang.annotation.ElementType.PACKAGE)
            public @interface Marked {
            }
            """,
        "org/example/library/Labelled.java", """
            package org.example.library;
            public abstract class Labelled {
                public abstract String label();
            }
            """
    );

    private final CompiledModule module;

    private StructureBuild(CompiledModule module) {
        this.module = module;
    }

    /**
     * Compiles the production and test sources of one judged module.
     *
     * @param root       an empty directory the build writes into
     * @param production the production sources, by their path below the source root
     * @param tests      the test sources, by their path below the source root
     * @return the build
     */
    static StructureBuild of(Path root, Map<String, String> production, Map<String, String> tests) {
        Path framework = compile(root.resolve("framework"), FRAMEWORK, List.of());
        Path main = compile(root.resolve("main"), production, List.of(framework));
        Path test = compile(root.resolve("test"), tests, List.of(main, framework));
        return new StructureBuild(
            new CompiledModule(main, test, List.of(root.resolve("main/src"), root.resolve("test/src")), true)
        );
    }

    /**
     * A fixture source whose classes say {@code inherits} where Java says the other word, which keeps the fixture
     * out of the inheritance rule that reads this test's own source.
     *
     * @param source the source
     * @return the source as Java spells it
     */
    static String inherits(String source) {
        return source.replace(" inherits ", " extends ");
    }

    /**
     * Writes and compiles sources into a directory of their own.
     *
     * @param root      the directory, which receives the sources under {@code src} and the classes under
     *                  {@code classes}
     * @param sources   the sources, by their path below the source root
     * @param classpath the compiled classes the sources use
     * @return the compiled classes
     */
    @SneakyThrows
    static Path compile(Path root, Map<String, String> sources, List<Path> classpath) {
        Path source = root.resolve("src");
        Path classes = Files.createDirectories(root.resolve("classes"));
        for (Map.Entry<String, String> file : sources.entrySet()) {
            Path path = source.resolve(file.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, file.getValue());
        }
        if (sources.isEmpty()) {
            return classes;
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        List<String> arguments = Stream.of(
            Stream.of("-d", classes.toString(), "-proc:none", "-parameters", "-g"),
            classpath.isEmpty() ? Stream.<String>empty() : Stream.of(
                "-classpath", classpath.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator))
            ),
            sources.keySet().stream().map(file -> source.resolve(file).toString())
        ).flatMap(stream -> stream).toList();
        int exit = compiler.run(null, null, null, arguments.toArray(String[]::new));
        assertEquals(0, exit, () -> "the fixture " + root + " compiles");
        return classes;
    }

    /**
     * The offences of one rule among the verdicts of a check.
     *
     * @param findings the verdicts
     * @param rule     the rule
     * @return its offences
     */
    static List<String> offences(List<Findings> findings, StructureRule rule) {
        return findings.stream().filter(finding -> finding.headline().equals(rule.headline())).findFirst()
            .orElseThrow().offences();
    }

    /**
     * The offences of one rule over this build.
     *
     * @param rule the rule
     * @return its offences
     */
    List<String> offences(StructureRule rule) {
        return offences(this.findings(), rule);
    }

    /**
     * The suppressions of this build that set no finding aside.
     *
     * @return one entry per suppression
     */
    List<String> unused() {
        return this.findings().getLast().offences();
    }

    /**
     * The production source root of this build.
     *
     * @return the directory
     */
    Path productionSources() {
        return this.module.sources().getFirst();
    }

    private List<Findings> findings() {
        return new ProjectStructureCheck(List.of(this.module)).findings();
    }
}

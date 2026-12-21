package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A production class fails when no production entry point reaches it, and every way a framework, a launcher or a
 * file of the module starts a class counts as one.
 *
 * <p>The fixtures are compiled for real, with the framework annotations they carry compiled apart onto the class
 * path, so each is outside the module the way a dependency's annotation is.
 */
class UnusedClassCheckTest {

    private static final Map<String, String> FRAMEWORK = Map.of(
        "org/springframework/stereotype/Component.java", """
            package org.springframework.stereotype;
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
            public @interface Component {
            }
            """,
        "org/springframework/context/annotation/Bean.java", """
            package org.springframework.context.annotation;
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
            public @interface Bean {
            }
            """,
        "org/apache/maven/plugins/annotations/Mojo.java", """
            package org.apache.maven.plugins.annotations;
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)
            public @interface Mojo {
            }
            """,
        "org/springframework/data/repository/Repository.java", """
            package org.springframework.data.repository;
            public interface Repository<T, I> {
            }
            """,
        "org/jspecify/annotations/NullMarked.java", """
            package org.jspecify.annotations;
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
            public @interface NullMarked {
            }
            """
    );
    private static final String MAIN = """
        package example;
        public final class Main {
            public static void main(String[] arguments) {
                new Used().run();
            }
        }
        """;
    private static final String USED = """
        package example;
        final class Used {
            void run() {
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void reportsAClassNoEntryPointReachesAndKeepsWhatTheLauncherReaches() {
        Module module = this.application(
            Map.of(
                "example/Main.java", MAIN, "example/Used.java", USED, "example/Leftover.java", """
                    package example;
                    final class Leftover {
                        void run() {
                            new Used().run();
                        }
                    }
                    """
            )
        );
        assertEquals(List.of("example.Leftover"), module.offences());
    }

    @Test
    void reportsEveryClassOfACycleNoEntryPointReaches() {
        Module module = this.application(
            Map.of(
                "example/Main.java", MAIN, "example/Used.java", USED, "example/Ping.java", """
                    package example;
                    final class Ping {
                        Pong next() {
                            return new Pong();
                        }
                    }
                    """, "example/Pong.java", """
                    package example;
                    final class Pong {
                        Ping next() {
                            return new Ping();
                        }
                    }
                    """
            )
        );
        assertEquals(List.of("example.Ping", "example.Pong"), module.offences(), "classes using each other are unused");
    }

    @Test
    void startsFromAnInstanceMainAsJavaTwentyFiveLaunchesIt() {
        Module module = this.application(
            Map.of(
                "example/Main.java", """
                    package example;
                    final class Main {
                        void main() {
                            new Used().run();
                        }
                    }
                    """, "example/Used.java", USED
            )
        );
        assertEquals(List.of(), module.offences());
    }

    @Test
    void startsFromEveryClassAFrameworkAnnotationMarks() {
        Module module = this.application(
            Map.of(
                "example/Service.java", """
                    package example;
                    @org.springframework.stereotype.Component
                    final class Service {
                        private final Used used = new Used();
                    }
                    """, "example/Used.java", USED, "example/Configuration.java", """
                    package example;
                    final class Configuration {
                        @org.springframework.context.annotation.Bean
                        Object clock() {
                            return new Object();
                        }
                    }
                    """, "example/Goal.java", """
                    package example;
                    @org.apache.maven.plugins.annotations.Mojo
                    final class Goal {
                    }
                    """
            )
        );
        assertEquals(List.of(), module.offences(), "a class, a method, and an annotation the class file alone keeps");
    }

    @Test
    void startsFromAClassACustomStereotypeMarksAndNotFromAnInertMarker() {
        Module module = this.application(
            Map.of(
                "example/UseCase.java", """
                    package example;
                    @org.springframework.stereotype.Component
                    @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
                    @interface UseCase {
                    }
                    """, "example/Booking.java", """
                    package example;
                    @UseCase
                    final class Booking {
                    }
                    """, "example/Marked.java", """
                    package example;
                    @org.jspecify.annotations.NullMarked
                    final class Marked {
                    }
                    """
            )
        );
        assertEquals(List.of("example.Marked"), module.offences());
    }

    @Test
    void startsFromARepositoryInterfaceAndReachesTheTypeItsSignatureNames() {
        Module module = this.application(
            Map.of(
                "example/Tasks.java", """
                    package example;
                    interface Tasks extends org.springframework.data.repository.Repository<Task, Long> {
                    }
                    """, "example/Task.java", """
                    package example;
                    final class Task {
                    }
                    """
            )
        );
        assertEquals(List.of(), module.offences());
    }

    @Test
    @SneakyThrows
    void startsFromEveryClassAFileBesideTheClassesNames() {
        Module module = this.application(
            Map.of(
                "example/Provider.java", """
                    package example;
                    public final class Provider {
                    }
                    """, "example/Rendered.java", """
                    package example;
                    public final class Rendered {
                    }
                    """
            )
        );
        Path services = Files.createDirectories(module.classes().resolve("META-INF/services"));
        Files.writeString(services.resolve("java.util.spi.ToolProvider"), "example.Provider\n");
        Path templates = Files.createDirectories(module.classes().resolve("templates"));
        Files.writeString(templates.resolve("page.html"), "<p th:text=\"${T(example/Rendered).NAME}\"></p>\n");
        assertEquals(List.of(), module.offences(), "a dotted and a slashed name");
    }

    @Test
    void reachesAClassByEverySpellingOfItsName() {
        Module module = this.application(
            Map.of(
                "example/Main.java", """
                    package example;
                    @Uses(Annotated.class)
                    public final class Main {
                        private final java.util.List<Generic> generics = java.util.List.of();
                        public static void main(String[] arguments) throws ReflectiveOperationException {
                            System.out.println(Literal.class);
                            Class.forName("example.Named");
                        }
                    }
                    """, "example/Uses.java", """
                    package example;
                    @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
                    @interface Uses {
                        Class<?> value();
                    }
                    """, "example/Annotated.java", "package example;\nfinal class Annotated {\n}\n",
                "example/Generic.java", "package example;\nfinal class Generic {\n}\n",
                "example/Literal.java", "package example;\nfinal class Literal {\n}\n",
                "example/Named.java", "package example;\nfinal class Named {\n}\n"
            )
        );
        assertEquals(List.of(), module.offences(), "a class literal, a signature, an annotation value and a string");
    }

    @Test
    void judgesANestAsItsTopLevelClass() {
        Module module = this.application(
            Map.of(
                "example/Main.java", MAIN, "example/Used.java", USED, "example/Outer.java", """
                    package example;
                    final class Outer {
                        static final class Inner {
                            Runnable task() {
                                return () -> new Inner();
                            }
                        }
                    }
                    """
            )
        );
        assertEquals(List.of("example.Outer"), module.offences(), "a nested class is part of the class around it");
    }

    @Test
    void keepsAConstantHolderAnotherSourceNamesAndReportsOneNothingNames() {
        Module module = this.application(
            Map.of(
                "example/Main.java", """
                    package example;
                    public final class Main {
                        public static void main(String[] arguments) {
                            System.out.println(Limits.MOST);
                        }
                    }
                    """, "example/Limits.java", """
                    package example;
                    final class Limits {
                        static final int MOST = 5;
                    }
                    """, "example/Forgotten.java", """
                    package example;
                    final class Forgotten {
                        static final String NAME = "forgotten";
                    }
                    """
            )
        );
        assertEquals(List.of("example.Forgotten"), module.offences(), "the compiler copies the constant into Main");
    }

    @Test
    void keepsTheDeclaredPublicInterfaceOfALibrary() {
        Module module = this.module(
            Map.of(
                "example/Api.java", """
                    package example;
                    public final class Api {
                        public void call() {
                            new Used().run();
                        }
                    }
                    """, "example/Used.java", USED, "example/Orphan.java", """
                    package example;
                    final class Orphan {
                    }
                    """
            ),
            false
        );
        assertEquals(List.of("example.Orphan"), module.offences(), "a library's public class is its interface");
    }

    @Test
    void keepsOnlyThePublicClassesOfThePackagesAModuleExports() {
        Module module = this.module(
            Map.of(
                "module-info.java", "module example {\n    exports example.api;\n}\n",
                "example/api/Api.java", "package example.api;\npublic final class Api {\n}\n",
                "example/internal/Hidden.java", "package example.internal;\npublic final class Hidden {\n}\n"
            ),
            false
        );
        assertEquals(List.of("example.internal.Hidden"), module.offences());
    }

    @Test
    @SneakyThrows
    void reportsSourcesThatProducedNoClassesAndPassesAModuleWithoutEither() {
        Path sources = Files.createDirectories(this.directory.resolve("src/example"));
        Path classes = Files.createDirectories(this.directory.resolve("classes"));
        assertTrue(new UnusedClassCheck(classes, List.of(sources), true).findings().clean());
        Files.writeString(sources.resolve("Main.java"), MAIN);
        assertEquals(
            List.of("production Java sources produced no class files under " + classes),
            new UnusedClassCheck(classes, List.of(sources), true).findings().offences()
        );
    }

    private Module application(Map<String, String> sources) {
        return this.module(sources, true);
    }

    @SneakyThrows
    private Module module(Map<String, String> sources, boolean application) {
        Path framework = this.compile("framework", FRAMEWORK, List.of());
        Path module = this.directory.resolve("module");
        Path classes = this.compile("module", sources, List.of(framework));
        return new Module(classes, module.resolve("src"), application);
    }

    @SneakyThrows
    private Path compile(String name, Map<String, String> sources, List<Path> classpath) {
        Path root = this.directory.resolve(name);
        Path source = root.resolve("src");
        Path classes = Files.createDirectories(root.resolve("classes"));
        for (Map.Entry<String, String> file : sources.entrySet()) {
            Path path = source.resolve(file.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, file.getValue());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        List<String> arguments = Stream.concat(
            Stream.of("-d", classes.toString(), "-proc:none"),
            Stream.concat(
                classpath.isEmpty() ? Stream.empty() : Stream.of("-classpath", classpath.getFirst().toString()),
                sources.keySet().stream().map(file -> source.resolve(file).toString())
            )
        ).toList();
        int exit = compiler.run(null, null, null, arguments.toArray(String[]::new));
        assertEquals(0, exit, () -> "the fixture " + name + " compiles");
        return classes;
    }

    /**
     * One compiled fixture module and how the check reads it.
     *
     * @param classes     its compiled classes
     * @param sources     its source root
     * @param application whether it is an application
     */
    private record Module(Path classes, Path sources, boolean application) {

        List<String> offences() {
            return new UnusedClassCheck(this.classes, List.of(this.sources), this.application).findings().offences();
        }
    }
}

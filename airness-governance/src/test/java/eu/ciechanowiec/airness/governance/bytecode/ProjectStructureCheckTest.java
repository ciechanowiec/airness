package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The check reads every module of the build at once, counting a caller in a module it does not judge, and a
 * suppression naming a rule on the declaration a finding is about, or on a class around it, sets that finding aside,
 * while one that sets nothing aside is a finding of its own.
 */
class ProjectStructureCheckTest {

    private static final String LIBRARY_STORE = """
        package example;
        public class Store {
            public String add(String item) {
                return item;
            }
            public void fill() {
                add("a");
            }
        }
        """;
    private static final String APPLICATION_MAIN = """
        package example.app;
        public final class Main {
            String run() {
                return new example.Store().add("b");
            }
        }
        """;
    private static final String SUPPRESSING_STORE = """
        package example;
        @SuppressWarnings("AirnessMethodLivesWithItsCaller")
        public final class Store {
            @SuppressWarnings("AirnessReturnValueIsRead")
            static int add(int item) {
                return item;
            }
            static int add(String item) {
                return item.length();
            }
            @SuppressWarnings({"unchecked", "AirnessParameterVaries"})
            private static int helper(int value) {
                return value;
            }
            @SuppressWarnings("AirnessDeprecatedIsUnused")
            void fill(int number, String text) {
                add(number);
                add(text);
            }
            static final class Inner {
                int value() {
                    return helper(2);
                }
            }
            @SuppressWarnings("AirnessReturnValueIsRead")
            static final class Counter {
                int next() {
                    return 1;
                }
                void step() {
                    next();
                    Runnable task = new Runnable() {
                        int tick() {
                            return 2;
                        }
                        @Override
                        public void run() {
                            tick();
                        }
                    };
                    task.run();
                }
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void countsACallerInAModuleItDoesNotJudge() {
        Path library = StructureBuild.compile(
            this.directory.resolve("library"), Map.of("example/Store.java", LIBRARY_STORE), List.of()
        );
        Path application = StructureBuild.compile(
            this.directory.resolve("application"), Map.of("example/app/Main.java", APPLICATION_MAIN),
            List.of(library)
        );
        Path none = this.directory.resolve("none");
        CompiledModule judged = new CompiledModule(library, none, List.of(this.directory.resolve("library/src")), true);
        CompiledModule context = new CompiledModule(
            application, none, List.of(this.directory.resolve("application/src")), false
        );
        assertEquals(
            List.of(),
            StructureBuild.offences(
                new ProjectStructureCheck(List.of(judged, context)).findings(), StructureRule.RETURN_VALUE
            )
        );
        assertEquals(
            List.of("example.Store.add returns a value none of its 1 call(s) reads"),
            StructureBuild.offences(new ProjectStructureCheck(List.of(judged)).findings(), StructureRule.RETURN_VALUE)
        );
    }

    @Test
    void setsAFindingAsideWhereASuppressionNamesItsRuleAndReportsOneThatSetsNothingAside() {
        StructureBuild build = StructureBuild.of(
            this.directory, Map.of("example/Store.java", SUPPRESSING_STORE), Map.of()
        );
        assertEquals(
            List.of("example.Store.add returns a value none of its 1 call(s) reads"),
            build.offences(StructureRule.RETURN_VALUE), "only the overload without the suppression is reported"
        );
        assertEquals(List.of(), build.offences(StructureRule.NESTED_CALLER), "the class around it suppresses it");
        assertEquals(List.of(), build.offences(StructureRule.PARAMETER_VALUE), "one of two names suppresses it");
        assertEquals(
            List.of(
                build.productionSources().resolve("example/Store.java")
                    + ": line 15: AirnessDeprecatedIsUnused sets no finding aside"
            ),
            build.unused()
        );
    }
}

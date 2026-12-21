package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A method whose every call drops its result is reported whichever way it is called, and one whose result a call, a
 * test or a method reference may read, or that overrides, is overridden or returns its receiver, stays.
 */
class ReturnValueRuleTest {

    private static final String STORE_FILE = "example/Store.java";
    private static final String DROPPING_STORE = """
        package example;
        public class Store {
            private final java.util.List<String> items = new java.util.ArrayList<>();
            boolean add(String item) {
                return this.items.add(item);
            }
            static long count(java.util.List<String> items) {
                return items.size();
            }
            void fill() {
                add("a");
                this.add("b");
                count(this.items);
                Runnable later = () -> this.add("c");
                later.run();
            }
        }
        """;
    private static final String SHELF = StructureBuild.inherits(
        """
            package example;
            final class Shelf inherits Store {
                void stock() {
                    super.add("d");
                    new Shelf().add("e");
                }
            }
            """
    );
    private static final String READ_STORE = """
        package example;
        public class Store implements java.util.function.Supplier<String> {
            String read() {
                return "a";
            }
            String peek() {
                return "b";
            }
            String hold() {
                return "c";
            }
            Store chained() {
                return this;
            }
            String shared() {
                return "d";
            }
            @Override
            public String get() {
                return "e";
            }
            @Override
            public String toString() {
                return "f";
            }
            void use() {
                read();
                String kept = read();
                System.out.println(kept);
                peek();
                java.util.function.Supplier<String> later = this::hold;
                chained();
                shared();
                get();
                toString();
            }
        }
        """;
    private static final String BRANCH = StructureBuild.inherits(
        """
            package example;
            final class Branch inherits Store {
                @Override
                String shared() {
                    return "g";
                }
            }
            """
    );
    private static final String TAG = StructureBuild.inherits(
        """
            package example;
            final class Tag inherits org.example.library.Labelled {
                @Override
                public String label() {
                    return "h";
                }
                void use() {
                    label();
                }
            }
            """
    );
    private static final String STORE_TEST = """
        package example;
        class StoreTest {
            boolean peeks() {
                return new Store().peek().isEmpty();
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void reportsAMethodWhoseEveryCallDropsItsResultWhicheverWayItIsCalled() {
        StructureBuild build = StructureBuild.of(
            this.directory, Map.of(STORE_FILE, DROPPING_STORE, "example/Shelf.java", SHELF), Map.of()
        );
        assertEquals(
            List.of(
                "example.Store.add returns a value none of its 5 call(s) reads",
                "example.Store.count returns a value none of its 1 call(s) reads"
            ),
            build.offences(StructureRule.RETURN_VALUE)
        );
    }

    @Test
    void keepsAMethodWhoseResultACallOrATestReadsOrThatOverridesOrReturnsItselfOrMayOverrideALibrary() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of(STORE_FILE, READ_STORE, "example/Branch.java", BRANCH, "example/Tag.java", TAG),
            Map.of("example/StoreTest.java", STORE_TEST)
        );
        assertEquals(List.of(), build.offences(StructureRule.RETURN_VALUE));
    }
}

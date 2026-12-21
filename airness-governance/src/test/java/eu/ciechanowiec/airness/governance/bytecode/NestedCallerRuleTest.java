package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A method only one class nested in its own calls is reported whichever kind of class that is and however it calls
 * the method, and one its own class, a test or a second nested class calls, or that is public, stays.
 */
class NestedCallerRuleTest {

    private static final String OUTER_FILE = "example/Outer.java";
    private static final String CALLED_INSIDE = """
        package example;
        public final class Outer {
            private static int member() {
                return 1;
            }
            private int inner() {
                return 2;
            }
            private int anonymous() {
                return 3;
            }
            private int local() {
                return 4;
            }
            private static int referenced() {
                return 5;
            }
            int calls() {
                Runnable task = new Runnable() {
                    @Override
                    public void run() {
                        System.out.println(anonymous());
                    }
                };
                task.run();
                final class Local {
                    int value() {
                        return local();
                    }
                }
                return new Local().value() + new Inner().value() + Member.value();
            }
            static final class Member {
                static int value() {
                    java.util.function.IntSupplier supplier = Outer::referenced;
                    return member() + supplier.getAsInt();
                }
            }
            final class Inner {
                int value() {
                    java.util.function.IntSupplier supplier = () -> inner();
                    return supplier.getAsInt();
                }
            }
        }
        """;
    private static final String CALLED_AROUND = """
        package example;
        public final class Outer {
            private int own() {
                return 1;
            }
            private int twice() {
                return 2;
            }
            int tested() {
                return 3;
            }
            public int open() {
                return 4;
            }
            int calls() {
                java.util.function.IntSupplier supplier = () -> own();
                return supplier.getAsInt() + new First().value() + new Second().value();
            }
            final class First {
                int value() {
                    return own() + twice() + tested() + open();
                }
            }
            final class Second {
                int value() {
                    return twice();
                }
            }
        }
        """;
    private static final String OUTER_TEST = """
        package example;
        class OuterTest {
            int calls() {
                return new Outer().tested();
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void reportsAMethodOnlyOneNestedClassCallsWhicheverKindOfClassItIs() {
        StructureBuild build = StructureBuild.of(this.directory, Map.of(OUTER_FILE, CALLED_INSIDE), Map.of());
        assertEquals(
            List.of(
                "example.Outer.anonymous is called only from example.Outer.1, nested in its class, so it belongs there",
                "example.Outer.inner is called only from example.Outer.Inner, nested in its class, so it belongs there",
                "example.Outer.local is called only from example.Outer.1Local, nested in its class, so it belongs"
                    + " there",
                "example.Outer.member is called only from example.Outer.Member, nested in its class, so it belongs"
                    + " there",
                "example.Outer.referenced is called only from example.Outer.Member, nested in its class, so it"
                    + " belongs there"
            ),
            build.offences(StructureRule.NESTED_CALLER)
        );
    }

    @Test
    void keepsAMethodItsOwnClassATestOrTwoNestedClassesCallOrThatIsPublic() {
        StructureBuild build = StructureBuild.of(
            this.directory, Map.of(OUTER_FILE, CALLED_AROUND), Map.of("example/OuterTest.java", OUTER_TEST)
        );
        assertEquals(List.of(), build.offences(StructureRule.NESTED_CALLER));
    }
}

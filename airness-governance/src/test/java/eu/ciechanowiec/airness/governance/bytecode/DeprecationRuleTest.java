package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A deprecated class, method or field the build still uses is reported whichever way it is used, and a use from
 * deprecated code, from a test or from inside the deprecated class is passed over.
 */
class DeprecationRuleTest {

    private static final String API_FILE = "example/Api.java";
    private static final String OLD_FILE = "example/Old.java";
    private static final String OLD = """
        package example;
        @Deprecated
        public final class Old {
            public static int value() {
                return 1;
            }
        }
        """;
    private static final String API = """
        package example;
        public final class Api {
            @Deprecated
            public static final java.util.List<String> NAMES = java.util.List.of();
            @Deprecated
            public static int legacy() {
                return 2;
            }
            @Deprecated
            public static int referenced() {
                return 3;
            }
            public static int current() {
                return legacy();
            }
        }
        """;
    private static final String CLIENT = """
        package example;
        final class Client {
            int run() {
                java.util.function.IntSupplier supplier = Api::referenced;
                return Old.value() + Api.legacy() + Api.NAMES.size() + supplier.getAsInt();
            }
        }
        """;
    private static final String MORE = """
        package example;
        final class More {
            int first() {
                return Api.legacy();
            }
            static final class Second {
                int value() {
                    return Api.legacy();
                }
            }
            static final class Third {
                int value() {
                    return Api.legacy();
                }
            }
        }
        """;
    private static final String RETIRING_API = """
        package example;
        public final class Api {
            @Deprecated
            public static int legacy() {
                return 2;
            }
            @Deprecated
            public static int older() {
                return legacy();
            }
        }
        """;
    private static final String NESTING_OLD = """
        package example;
        @Deprecated
        public final class Old {
            static int value() {
                return Inner.ONE + Api.legacy();
            }
            static final class Inner {
                static final Integer ONE = 1;
                int outer() {
                    return Old.value();
                }
            }
        }
        """;
    private static final String OLDER = """
        package example;
        @Deprecated
        final class Older {
            int value() {
                return Old.value();
            }
        }
        """;
    private static final String API_TEST = """
        package example;
        class ApiTest {
            int pins() {
                return Api.legacy() + Api.older() + Old.value();
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void reportsADeprecatedClassMethodOrFieldTheBuildStillUsesWhicheverWayItUsesIt() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of(OLD_FILE, OLD, API_FILE, API, "example/Client.java", CLIENT, "example/More.java", MORE),
            Map.of()
        );
        assertEquals(
            List.of(
                "example.Api.NAMES is deprecated, yet example.Client still use(s) it",
                "example.Api.legacy is deprecated, yet example.Client, example.More, example.More.Second and 1 more"
                    + " still use(s) it",
                "example.Api.referenced is deprecated, yet example.Client still use(s) it",
                "example.Old is deprecated, yet example.Client still use(s) it"
            ),
            build.offences(StructureRule.DEPRECATED_USE)
        );
    }

    @Test
    void passesOverADeprecatedUseFromDeprecatedCodeOrATestOrFromInsideIt() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of(API_FILE, RETIRING_API, OLD_FILE, NESTING_OLD, "example/Older.java", OLDER),
            Map.of("example/ApiTest.java", API_TEST)
        );
        assertEquals(List.of(), build.offences(StructureRule.DEPRECATED_USE));
    }
}

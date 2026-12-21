package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A package of exceptions alone is reported whether its exceptions come from the platform or from one another, while a
 * package only test sources hold is not, and an abstract class no class of the build, a test or an anonymous class
 * included, is a subclass of is reported.
 */
class HierarchyRulesTest {

    private static final String REFUSED = """
        package example.errors;
        public class Refused extends RuntimeException {
            public Refused(String message) {
                super(message);
            }
        }
        """;
    private static final String MISSING = StructureBuild.inherits(
        """
            package example.errors;
            public final class Missing inherits Refused {
                public Missing(String message) {
                    super(message);
                }
            }
            """
    );
    private static final String UNREAD = StructureBuild.inherits(
        """
            package example.errors;
            public final class Unread inherits java.io.IOException {
                public Unread(String message) {
                    super(message);
                }
            }
            """
    );
    private static final String GONE = StructureBuild.inherits(
        """
            package example.store;
            public final class Gone inherits IllegalStateException {
                public Gone(String message) {
                    super(message);
                }
            }
            """
    );
    private static final String STORE = """
        package example.store;
        public final class Store {
            void fail() {
                throw new Gone("gone");
            }
        }
        """;
    private static final String PROBED = StructureBuild.inherits(
        """
            package example.probe;
            final class Probed inherits RuntimeException {
            }
            """
    );
    private static final String SQUARE = StructureBuild.inherits(
        "package example;\nfinal class Square inherits Base {\n}\n"
    );
    private static final String KIND_TEST = StructureBuild.inherits(
        "package example;\nclass KindTest inherits Kind {\n}\n"
    );
    private static final String USE = """
        package example;
        final class Use {
            Object make() {
                return new Anonymous() {
                };
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void reportsAPackageOfExceptionsAloneAndKeepsOneBesideCode() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of(
                "example/errors/Refused.java", REFUSED,
                "example/errors/Missing.java", MISSING,
                "example/errors/Unread.java", UNREAD,
                "example/store/Gone.java", GONE,
                "example/store/Store.java", STORE
            ),
            Map.of()
        );
        assertEquals(
            List.of("the package example.errors holds only the exceptions Missing, Refused, Unread"),
            build.offences(StructureRule.EXCEPTION_PACKAGE)
        );
    }

    @Test
    void leavesAPackageOfExceptionsOnlyTestSourcesHoldAlone() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of("example/store/Gone.java", GONE, "example/store/Store.java", STORE),
            Map.of("example/probe/Probed.java", PROBED)
        );
        assertEquals(List.of(), build.offences(StructureRule.EXCEPTION_PACKAGE));
    }

    @Test
    void reportsAnAbstractClassNoClassOfTheBuildIsASubclassOf() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of(
                "example/Shape.java", "package example;\npublic abstract class Shape {\n    abstract int area();\n}\n",
                "example/Base.java", "package example;\npublic abstract class Base {\n}\n",
                "example/Kind.java", "package example;\npublic abstract class Kind {\n}\n",
                "example/Anonymous.java", "package example;\npublic abstract class Anonymous {\n}\n",
                "example/Square.java", SQUARE,
                "example/Use.java", USE,
                "example/Named.java", "package example;\npublic interface Named {\n}\n"
            ),
            Map.of("example/KindTest.java", KIND_TEST)
        );
        assertEquals(
            List.of("example.Shape is abstract, yet no class of the build is a subclass of it"),
            build.offences(StructureRule.ABSTRACT_CLASS)
        );
    }
}

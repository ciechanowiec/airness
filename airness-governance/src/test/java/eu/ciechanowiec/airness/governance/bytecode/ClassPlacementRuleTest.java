package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A class only one other package uses, and that uses nothing of its own package, is reported whichever way that
 * package uses it, and a class any other package, its own package, its test, a framework or a source names stays.
 */
class ClassPlacementRuleTest {

    private static final String TEXTS_FILE = "example/text/Texts.java";
    private static final String MAIN_FILE = "example/app/Main.java";
    private static final String SPARE = "package example.text;\nfinal class Spare {\n}\n";
    private static final String TEXTS = """
        package example.text;
        public final class Texts {
            public static String trim(String value) {
                return value.strip();
            }
        }
        """;
    private static final String MAIN = """
        package example.app;
        public final class Main {
            String run(String value) {
                return example.text.Texts.trim(value);
            }
        }
        """;
    private static final String WORDS = """
        package example.text;
        final class Words {
            String first(String value) {
                return Texts.trim(value);
            }
        }
        """;
    private static final String PAGE = """
        package example.web;
        public final class Page {
            String title(String value) {
                return example.text.Texts.trim(value);
            }
        }
        """;
    private static final String TEXTS_TEST = """
        package example.text;
        class TextsTest {
            String trims() {
                return Texts.trim(" a ");
            }
        }
        """;
    private static final String SPACED_TEXTS = """
        package example.text;
        public final class Texts {
            public static String trim(String value) {
                return Spaces.strip(value);
            }
        }
        """;
    private static final String SPACES = """
        package example.text;
        final class Spaces {
            static String strip(String value) {
                return value.strip();
            }
        }
        """;
    private static final String SERVICE = """
        package example.web;
        @org.springframework.stereotype.Component
        public final class Service {
            public String run(String value) {
                return value.strip();
            }
        }
        """;
    private static final String SERVICE_MAIN = """
        package example.app;
        public final class Main {
            String run(example.web.Service service) {
                return service.run(example.text.Texts.trim("a"));
            }
        }
        """;
    private static final String LIMITS = """
        package example.text;
        public final class Limits {
            public static final int WIDTH = 80;
            public static int width() {
                return WIDTH;
            }
        }
        """;
    private static final String LIMITS_MAIN = """
        package example.app;
        public final class Main {
            int run() {
                return example.text.Limits.width();
            }
        }
        """;
    private static final String LIMITS_PAGE = """
        package example.web;
        final class Page {
            int width() {
                return example.text.Limits.WIDTH;
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void reportsAClassOnlyOneOtherPackageUsesWhicheverWayItUsesIt() {
        List<String> uses = List.of(
            "String run(String value) { return example.text.Texts.trim(value); }",
            "java.util.function.UnaryOperator<String> run() { return example.text.Texts::trim; }",
            "java.util.function.Supplier<example.text.Texts> run() { return example.text.Texts::new; }",
            "java.util.List<example.text.Texts> run() { return java.util.List.of(); }"
        );
        IntStream.range(0, uses.size()).forEach(
            index -> assertEquals(
                List.of(
                    "example.text.Texts is used only from example.app and uses nothing of its own package, so it"
                        + " belongs there"
                ),
                this.placed(index, uses.get(index)), uses.get(index)
            )
        );
    }

    @Test
    void keepsAClassItsOwnPackageOrASecondPackageOrItsTestUses() {
        StructureBuild sibling = StructureBuild.of(
            this.directory.resolve("sibling"),
            Map.of(TEXTS_FILE, TEXTS, MAIN_FILE, MAIN, "example/text/Words.java", WORDS), Map.of()
        );
        StructureBuild second = StructureBuild.of(
            this.directory.resolve("second"),
            Map.of(TEXTS_FILE, TEXTS, MAIN_FILE, MAIN, "example/web/Page.java", PAGE), Map.of()
        );
        StructureBuild tested = StructureBuild.of(
            this.directory.resolve("tested"),
            Map.of(TEXTS_FILE, TEXTS, MAIN_FILE, MAIN), Map.of("example/text/TextsTest.java", TEXTS_TEST)
        );
        assertEquals(List.of(), sibling.offences(StructureRule.CLASS_PLACEMENT), "a sibling uses it");
        assertEquals(List.of(), second.offences(StructureRule.CLASS_PLACEMENT), "two packages use it");
        assertEquals(List.of(), tested.offences(StructureRule.CLASS_PLACEMENT), "its test in its own package uses it");
    }

    @Test
    void keepsAClassThatUsesItsOwnPackageOrThatAFrameworkStartsOrNothingUses() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of(
                TEXTS_FILE, SPACED_TEXTS,
                "example/text/Spaces.java", SPACES,
                "example/web/Service.java", SERVICE,
                MAIN_FILE, SERVICE_MAIN,
                "example/spare/Spare.java", "package example.spare;\npublic final class Spare {\n}\n"
            ),
            Map.of()
        );
        assertEquals(List.of(), build.offences(StructureRule.CLASS_PLACEMENT));
    }

    @Test
    void readsTheSourcesForAUseTheClassFilesKeepNoTraceOf() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of("example/text/Limits.java", LIMITS, MAIN_FILE, LIMITS_MAIN, "example/web/Page.java", LIMITS_PAGE),
            Map.of()
        );
        assertEquals(List.of(), build.offences(StructureRule.CLASS_PLACEMENT), "a constant is copied into its user");
    }

    private List<String> placed(int index, String use) {
        return StructureBuild.of(
            this.directory.resolve("use" + index),
            Map.of(
                TEXTS_FILE, TEXTS,
                "example/text/Spare.java", SPARE,
                "example/text/package-info.java", "@org.example.library.Marked\npackage example.text;\n",
                MAIN_FILE, "package example.app;\npublic final class Main {\n    " + use + "\n}\n"
            ),
            Map.of("example/text/Spare.java", SPARE)
        ).offences(StructureRule.CLASS_PLACEMENT);
    }
}

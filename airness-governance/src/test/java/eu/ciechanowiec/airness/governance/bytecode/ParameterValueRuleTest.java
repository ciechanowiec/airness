package eu.ciechanowiec.airness.governance.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A parameter every call of its own class passes the same constant is reported whichever constant it is and
 * whatever the other arguments compute, in production and test code alike, and one the calls vary, another class or
 * a method reference passes, or the method assigns stays.
 */
class ParameterValueRuleTest {

    private static final String SIZES_FILE = "example/Sizes.java";
    private static final String LEVEL = "package example;\nenum Level {\n    LOW, HIGH\n}\n";
    private static final String CONSTANT_SIZES = """
        package example;
        public final class Sizes {
            private static final java.util.regex.Pattern DIGITS = java.util.regex.Pattern.compile("\\\\d+");
            private static final String NAME = "name";
            private static boolean strictness;
            private static int counter;
            private int size;
            private static String sized(int width, String name, boolean strict, Level level, Object hint,
                java.util.regex.Pattern pattern, Class<?> type, long count) {
                return width + name + strict + level + hint + pattern + type + count;
            }
            String first() {
                return sized(80, NAME, true, Level.HIGH, null, DIGITS, String.class, 7L);
            }
            String second() {
                java.util.function.Supplier<String> later = () -> sized(80, "name", true, Level.HIGH, null,
                    DIGITS, String.class, 7L);
                return later.get();
            }
            private static String mixed(int start, int sum, long wide, int item, int length, Object grid,
                Object ints, Object strings, String text, int negative, int counted, Object built,
                java.util.function.IntSupplier supplier, int field, int maximum, int stored, int assigned,
                Class<?> arrays, boolean flag, boolean strict, Object... rest) {
                return "" + start + sum + wide + item + length + grid + ints + strings + text + negative
                    + counted + built + supplier + field + maximum + stored + assigned + arrays + flag
                    + strict + rest.length;
            }
            String third(int a, int[] numbers, Object object) {
                int kept;
                int moved = a;
                return mixed(80, a + 1, (long) a, numbers[0], numbers.length, new int[2][3], new int[a],
                    new String[a], (String) object, -a, moved++, new StringBuilder(), () -> 1, this.size,
                    Math.max(a, 2), kept = a, counter = a, String[].class, false, strictness, "x", "y");
            }
        }
        """;
    private static final String SIZES_TEST = """
        package example;
        class SizesTest {
            private static String quoted(String text, char mark) {
                return mark + text + mark;
            }
            String quotes() {
                return quoted("a", '"') + quoted("b", '"');
            }
        }
        """;
    private static final String VARIED_SIZES = """
        package example;
        public final class Sizes {
            private static int varied(int width) {
                return width;
            }
            private static int chosen(int width) {
                return width;
            }
            private static int referenced(int width) {
                return width;
            }
            private static int assigned(int width) {
                width = Math.max(width, 1);
                return width;
            }
            private int counted(int width) {
                width++;
                return width;
            }
            private static int switched(int width, int kind) {
                return switch (kind) {
                    case 1 -> width;
                    case 2 -> width + 1;
                    default -> 0;
                } + switch (kind) {
                    case 10 -> 1;
                    case 1000 -> 2;
                    default -> 3;
                };
            }
            record Pair(int left, int right) {
            }
            static int shared(int width) {
                return width;
            }
            public static int open(int width) {
                return width;
            }
            int all(boolean wide) {
                java.util.function.IntUnaryOperator operator = Sizes::referenced;
                return varied(80) + varied(40) + chosen(wide ? 80 : 40) + operator.applyAsInt(80)
                    + assigned(80) + counted(80) + shared(80) + open(80) + switched(varied(3), varied(1))
                    + new Pair(1, 2).hashCode();
            }
        }
        """;
    private static final String OTHER = """
        package example;
        final class Other {
            int run() {
                return Sizes.shared(80);
            }
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void reportsAParameterEveryCallOfItsClassPassesOneConstantWhicheverConstantItIs() {
        StructureBuild build = StructureBuild.of(
            this.directory,
            Map.of("example/Level.java", LEVEL, SIZES_FILE, CONSTANT_SIZES),
            Map.of("example/SizesTest.java", SIZES_TEST)
        );
        assertEquals(
            List.of(
                "the parameter arrays of example.Sizes.mixed receives String[].class from each of its 1 call(s)",
                "the parameter count of example.Sizes.sized receives 7 from each of its 2 call(s)",
                "the parameter flag of example.Sizes.mixed receives false from each of its 1 call(s)",
                "the parameter hint of example.Sizes.sized receives null from each of its 2 call(s)",
                "the parameter level of example.Sizes.sized receives example.Level.HIGH from each of its 2 call(s)",
                "the parameter mark of example.SizesTest.quoted receives '\"' from each of its 2 call(s)",
                "the parameter name of example.Sizes.sized receives \"name\" from each of its 2 call(s)",
                "the parameter pattern of example.Sizes.sized receives example.Sizes.DIGITS from each of its 2 call(s)",
                "the parameter start of example.Sizes.mixed receives 80 from each of its 1 call(s)",
                "the parameter strict of example.Sizes.mixed receives example.Sizes.strictness from each of its 1"
                    + " call(s)",
                "the parameter strict of example.Sizes.sized receives true from each of its 2 call(s)",
                "the parameter type of example.Sizes.sized receives java.lang.String.class from each of its 2 call(s)",
                "the parameter width of example.Sizes.sized receives 80 from each of its 2 call(s)"
            ),
            build.offences(StructureRule.PARAMETER_VALUE)
        );
    }

    @Test
    void keepsAParameterTheCallsVaryOrAnotherClassOrAReferencePassesOrTheMethodAssigns() {
        StructureBuild build = StructureBuild.of(
            this.directory, Map.of(SIZES_FILE, VARIED_SIZES, "example/Other.java", OTHER), Map.of()
        );
        assertEquals(List.of(), build.offences(StructureRule.PARAMETER_VALUE));
    }
}

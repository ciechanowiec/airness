package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeclarationCheckstyleTest {

    private static final String ACCESS = "AirnessNestedTypeStatesItsAccess";
    private static final String PROTECTED = "AirnessNestedTypeIsNotProtected";
    private static final String RECORD = "AirnessRecordConstructorIsCompact";
    private static final String BOUND = "AirnessTypeBoundIsNotObject";
    private static final String EMPTY = "AirnessClassBodyIsNotEmpty";
    private static final String CHECKED = "AirnessExceptionIsUnchecked";
    private static final String MAIN = "AirnessMainIsAnEntryPoint";
    private static final String MODULE = "AirnessModuleDeclaresSomething";

    @Test
    void reportsANestedTypeOfEveryKindWithoutAnAccessModifier(@TempDir Path directory) {
        List<String> members = List.of(
            "static final class Nested { }", "interface Nested { }", "record Nested(int value) { }",
            "@interface Nested { }", "final class Nested { }"
        );
        assertEquals(
            List.of(), members.stream().filter(member -> nested(directory, ACCESS, member, "") != 1).toList(),
            "each nested type without a modifier is reported"
        );
        assertEquals(1, members(directory, ACCESS, "protected static final class Holder { class Nested { } }"));
    }

    @Test
    void leavesAnEnumAStatedAccessAndABoundedHolderAlone(@TempDir Path directory) {
        List<String> members = List.of(
            "enum Nested { ONE }", "private static final class Nested { }", "public interface Nested { }",
            "protected record Nested(int value) { }", "private interface Holder { final class Nested { } }",
            "private @interface Holder { final class Nested { } }"
        );
        assertEquals(
            List.of(), members.stream().filter(member -> nested(directory, ACCESS, member, "") != 0).toList(),
            "no stated access, enum or interface member is reported"
        );
        assertEquals(0, nested(directory, ACCESS, "", "final class Nested { }"), "an anonymous holder bounds it");
        assertEquals(0, members(directory, ACCESS, "final class Nested { }"), "so does a package-private holder");
    }

    @Test
    void reportsAProtectedNestedTypeOfEveryKindButAnEnum(@TempDir Path directory) {
        List<String> kinds = List.of("static final class", "interface", "@interface");
        assertEquals(
            List.of(),
            kinds.stream().map("protected %s Nested { int value(); }"::formatted)
                .filter(member -> nested(directory, PROTECTED, member, "") != 1).toList(),
            "each protected nested type is reported"
        );
        assertEquals(1, nested(directory, PROTECTED, "protected record Nested(int value) { }", ""));
        assertEquals(0, nested(directory, PROTECTED, "protected enum Nested { ONE }", ""));
        assertEquals(0, nested(directory, PROTECTED, "public interface Nested { int value(); }", ""));
    }

    @Test
    void reportsARecordConstructorThatOnlyRestatesTheAssignments(@TempDir Path directory) {
        List<String> constructors = List.of(
            "Pair(int left, String right) { this.left = left; this.right = right; }",
            "Pair(int left, String right) { this.right = right; this.left = left; }",
            "Pair(int left, String right) { java.util.Objects.requireNonNull(right); this.left = left; "
                + "this.right = right; }",
            "Pair { }", "Pair {\n// Nothing to check.\n}"
        );
        assertEquals(
            List.of(), constructors.stream().filter(body -> constructed(directory, body) != 1).toList(),
            "each restating constructor is reported"
        );
    }

    @Test
    void leavesARecordConstructorThatDoesMoreAlone(@TempDir Path directory) {
        List<String> constructors = List.of(
            "Pair(int left, String right) { this.left = left + 1; this.right = right; }",
            "Pair(int left, String right) { this.left = left; this.right = right; validate(); }",
            "Pair(int left) { this(left, \"\"); }",
            "Pair { java.util.Objects.requireNonNull(right); }",
            "@Deprecated Pair { }"
        );
        assertEquals(
            List.of(), constructors.stream().filter(body -> constructed(directory, body) != 0).toList(),
            "no constructor that does more is reported"
        );
    }

    @Test
    void reportsABoundOfObjectInEverySpelling(@TempDir Path directory) {
        assertEquals(1, members(directory, BOUND, "<T extends Object> void take(T value) { }"));
        assertEquals(1, members(directory, BOUND, "<T extends java.lang.Object> void take(T value) { }"));
        assertEquals(1, members(directory, BOUND, "void take(java.util.List<? extends Object> values) { }"));
        assertEquals(0, members(directory, BOUND, "<T extends Comparable<T>> void take(T value) { }"));
        assertEquals(0, members(directory, BOUND, "<T extends Object & Comparable<T>> void take(T value) { }"));
        assertEquals(0, members(directory, BOUND, "void take(java.util.List<?> values) { }"));
    }

    @Test
    void reportsAnEmptyClassOrEnumUnlessItExtendsOrExplains(@TempDir Path directory) {
        List<String> empty = List.of(
            "final class Empty {\n}", "abstract class Empty implements Runnable {\n}", "enum Empty {\n}",
            "enum Empty {\n;\n}", "@Deprecated\nfinal class Empty {\n}"
        );
        assertEquals(
            List.of(), empty.stream().filter(source -> CheckstyleRule.findings(directory, source, EMPTY) != 1)
                .toList(),
            "each empty type is reported"
        );
        List<String> explained = List.of(
            "final class Empty extends RuntimeException {\n}", "final class Empty implements Runnable {\n}",
            "final class Empty {\n// Marks the package.\n}",
            "/*" + "*\n * Marks the package.\n */\nfinal class Empty {\n}",
            "interface Empty {\n}", "record Empty() {\n}", "enum Empty {\n    ONE\n}"
        );
        assertEquals(
            List.of(), explained.stream().filter(source -> CheckstyleRule.findings(directory, source, EMPTY) != 0)
                .toList(),
            "no explained or derived type is reported"
        );
    }

    @Test
    void reportsACheckedExceptionInEverySpelling(@TempDir Path directory) {
        List<String> checked = List.of(
            extending("Exception"), extending("Throwable"), extending("java.lang.Exception")
        );
        assertEquals(
            List.of(), checked.stream().filter(source -> CheckstyleRule.findings(directory, source, CHECKED) != 1)
                .toList(),
            "each checked exception is reported"
        );
        assertEquals(0, CheckstyleRule.findings(directory, extending("RuntimeException"), CHECKED));
    }

    @Test
    void reportsAMainTheLauncherCannotStart(@TempDir Path directory) {
        List<String> mains = List.of(
            "int main() { return 0; }", "void main(int count) { }", "void main(String first, String second) { }",
            "private void main() { }", "static void main(java.util.List<String> args) { }"
        );
        assertEquals(
            List.of(), mains.stream().filter(member -> members(directory, MAIN, member) != 1).toList(),
            "each unlaunchable main is reported"
        );
        assertEquals(1, nested(directory, MAIN, "", "void main() { }"), "a main in an anonymous class too");
    }

    @Test
    void leavesEveryLauncherEntryPointAlone(@TempDir Path directory) {
        List<String> mains = List.of(
            "void main() { }", "static void main(String[] args) { }", "static void main(String... args) { }",
            "protected void main(String[] args) { }", "@Override public String toString() { return \"main\"; }"
        );
        assertEquals(
            List.of(), mains.stream().filter(member -> members(directory, MAIN, member) != 0).toList(),
            "no entry point is reported"
        );
    }

    @Test
    void reportsAModuleDeclarationWithoutDirectives(@TempDir Path directory) {
        assertEquals(1, CheckstyleRule.findings(directory, "module sample.empty {\n}\n", MODULE));
        assertEquals(1, CheckstyleRule.findings(directory, "module sample.empty {\n// Nothing yet.\n}\n", MODULE));
        String full = "module sample.full {\n    requires java.sql;\n}\n";
        assertEquals(0, CheckstyleRule.findings(directory, full, MODULE));
    }

    private static int nested(Path directory, String rule, String member, String anonymousMember) {
        String source = """
            public final class Sample {
                %s

                void run() {
                    Runnable task = new Runnable() {
                        %s

                        @Override
                        public void run() {
                            Sample.this.hashCode();
                        }
                    };
                    task.run();
                }
            }
            """.formatted(member, anonymousMember);
        return CheckstyleRule.findings(directory, source, rule);
    }

    private static int members(Path directory, String rule, String member) {
        String source = """
            final class Sample {
                %s
            }
            """.formatted(member);
        return CheckstyleRule.findings(directory, source, rule);
    }

    private static int constructed(Path directory, String constructor) {
        String source = """
            record Pair(int left, String right) {
                %s

                void validate() {
                    java.util.Objects.requireNonNull(this.right);
                }
            }
            """.formatted(constructor);
        return CheckstyleRule.findings(directory, source, RECORD);
    }

    private static String extending(String base) {
        return "final class Failure extends " + base + " {\n}";
    }
}

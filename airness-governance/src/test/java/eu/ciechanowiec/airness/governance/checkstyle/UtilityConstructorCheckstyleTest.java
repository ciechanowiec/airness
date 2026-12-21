package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A class whose only members are static is a utility class even when one of them is the entry point of a
 * program, so it still hides its constructor. A class with an instance entry point is not such a class.
 */
class UtilityConstructorCheckstyleTest {

    private static final String RULE = "HideUtilityClassConstructor";

    @Test
    void reportsAStaticOnlyClassWhoseOnlyMemberIsAMain(@TempDir Path directory) {
        List<String> mains = List.of(
            "static void main(String[] args) {}", "public static void main(String[] args) {}",
            "public static void main(String... args) {}", "static void main() {}"
        );

        assertEquals(
            List.of(), mains.stream().filter(main -> findings(directory, main) != 1).toList(),
            "each static entry point leaves the class a utility class"
        );
    }

    @Test
    void leavesAClassWithAnInstanceMainAlone(@TempDir Path directory) {
        List<String> mains = List.of("void main() {}", "void main(String[] args) {}");

        assertEquals(
            List.of(), mains.stream().filter(main -> findings(directory, main) != 0).toList(),
            "an instance entry point needs an instance to run on"
        );
    }

    private static int findings(Path directory, String main) {
        return CheckstyleRule.findings(directory, "package example;\nfinal class Tool {\n    " + main + "\n}\n", RULE);
    }
}

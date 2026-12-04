package eu.ciechanowiec.airness.governance.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The package-size check counts the Java files of each package directory on its own and reports every
 * directory above the limit with its count.
 */
class PackageSizeCheckTest {

    private static final List<Path> ROOTS = List.of(Path.of("src/main/java"), Path.of("src/test/java"));
    private static final String MAIN = "src/main/java/sample/";
    private static final String TEST = "src/test/java/sample/";
    private static final String OVERSIZED = "more than";

    @Test
    void passesAPackageAtTheLimit() {
        Path root = filled(new GitFixture("size-at-limit"), MAIN, PackageSizeCheck.LIMIT).root();
        assertTrue(
            Verdicts.clean(new PackageSizeCheck(root, ROOTS).findings()),
            "a package of exactly the limit still covers one area"
        );
    }

    @Test
    void reportsAPackageAboveTheLimitWithItsCount() {
        Path root = filled(new GitFixture("size-above"), MAIN, PackageSizeCheck.LIMIT + 1).root();
        assertEquals(
            List.of("src/main/java/sample holds 41"),
            Verdicts.offences(new PackageSizeCheck(root, ROOTS).findings(), OVERSIZED),
            "the offence names the directory to split and how far it went"
        );
    }

    @Test
    void countsAMainPackageAndItsTestPackageApart() {
        GitFixture fixture = filled(new GitFixture("size-apart"), MAIN, PackageSizeCheck.LIMIT);
        Path root = filled(fixture, TEST, PackageSizeCheck.LIMIT).root();
        PackageSizeCheck check = new PackageSizeCheck(root, ROOTS);
        assertEquals(2 * PackageSizeCheck.LIMIT, check.scanned(), "both trees are read");
        assertTrue(Verdicts.clean(check.findings()), "two directories of one package name are two counts");
    }

    @Test
    void countsASubpackageApartFromThePackageAboveIt() {
        GitFixture fixture = filled(new GitFixture("size-nested"), MAIN, PackageSizeCheck.LIMIT);
        Path root = filled(fixture, MAIN + "inner/", PackageSizeCheck.LIMIT).root();
        assertTrue(
            Verdicts.clean(new PackageSizeCheck(root, ROOTS).findings()),
            "a package holds the packages beneath it, not their files"
        );
    }

    @Test
    void leavesOutTheDeclarationsThatDeclareNoType() {
        GitFixture fixture = filled(new GitFixture("size-declarations"), MAIN, PackageSizeCheck.LIMIT)
            .write(MAIN + "package-info.java", "package sample;\n")
            .write("src/main/java/module-info.java", "module sample {\n}\n");
        Path root = filled(fixture, "src/main/java/", 0).root();
        assertTrue(
            Verdicts.clean(new PackageSizeCheck(root, ROOTS).findings()),
            "a package-info beside the limit's worth of types is no type of its own"
        );
    }

    @Test
    void countsOnlyJavaSources() {
        GitFixture fixture = filled(new GitFixture("size-other"), MAIN, PackageSizeCheck.LIMIT);
        Path root = fixture.write(MAIN + "notes.md", "# Notes\n").write(MAIN + "Sample.kt", "class Sample\n").root();
        assertTrue(Verdicts.clean(new PackageSizeCheck(root, ROOTS).findings()), "only Java files are counted");
    }

    @Test
    void reportsAnEmptyScopeAsNothingRead() {
        Path root = filled(new GitFixture("size-empty"), MAIN, PackageSizeCheck.LIMIT + 1).root();
        PackageSizeCheck check = new PackageSizeCheck(root, List.of(Path.of("src/main/kotlin")));
        assertEquals(0, check.scanned(), "a root that names nothing read nothing");
        assertTrue(Verdicts.clean(check.findings()), "which is why the caller refuses a zero scope");
    }

    private static GitFixture filled(GitFixture fixture, String directory, int count) {
        GitFixture written = fixture;
        for (int index = 0; index < count; index++) {
            String name = "Type" + index;
            written = written.write(directory + name + ".java", "package sample;\n\nfinal class " + name + " {\n}\n");
        }
        return written;
    }
}

package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The structure rules read every module of the build at once, so a class of one module that only a package of another
// uses is named, once, by the module that reaches the goal last, and a suppression naming the rule sets it aside.
@Tag("repository")
@ResourceLock("repository")
class ProjectStructureTest {

    private static final String GOAL = "airness:project-structure";
    private static final String COMPILE = "compile";
    private static final String WORDS = "core/src/main/java/org/sample/core/text/Words.java";

    private static final String PACKAGING = "$1    <packaging>pom</packaging>\n";
    private static final String MODULES = """

            <modules>
                <module>core</module>
                <module>app</module>
            </modules>
        $1""";

    private static final String CORE_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>org.sample</groupId>
                <artifactId>consumer</artifactId>
                <version>9.4.2</version>
            </parent>

            <artifactId>core</artifactId>
        </project>
        """;

    private static final String APP_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>org.sample</groupId>
                <artifactId>consumer</artifactId>
                <version>9.4.2</version>
            </parent>

            <artifactId>app</artifactId>

            <dependencies>
                <dependency>
                    <groupId>org.sample</groupId>
                    <artifactId>core</artifactId>
                    <version>${project.version}</version>
                    <scope>compile</scope>
                </dependency>
            </dependencies>
        </project>
        """;

    private static final String WORDS_SOURCE = """
        package org.sample.core.text;

        /**
         * Reads the words of a text.
         */
        public final class Words {

            /**
             * The first word of a text.
             *
             * @param text the text
             * @return its first word
             */
            public String first(String text) {
                return text.strip().split(" ", 2)[0];
            }
        }
        """;

    private static final String GREETING = """
        package org.sample.app;

        import org.sample.core.text.Words;

        /**
         * Greets a person by the first word of their name.
         */
        public final class Greeting {

            /**
             * The greeting for a person.
             *
             * @param name the person's name
             * @return the greeting
             */
            public String greet(String name) {
                return "Hello, " + new Words().first(name);
            }
        }
        """;

    @Test
    void aClassOnlyAPackageOfAnotherModuleUsesFailsTheBuild() {
        assertEquals(1, Run.PLACED.status(), Run.PLACED::toString);
    }

    @Test
    void theClassAndThePackageItBelongsInAreNamed() {
        assertTrue(
            Run.PLACED.matches("org[.]sample[.]core[.]text[.]Words is used only from org[.]sample[.]app"),
            Run.PLACED::toString
        );
    }

    @Test
    void theRulesRunOnceForTheWholeBuild() {
        assertEquals(1, Run.PLACED.count("Project structure judges the classes of 3 module"), Run.PLACED::toString);
    }

    @Test
    void aSuppressionNamingTheRuleSetsTheFindingAside() {
        assertEquals(0, Run.SUPPRESSED.status(), Run.SUPPRESSED::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("project-structure").delete("src")
            .edit(
                "pom.xml", pom -> pom.replaceFirst("(<version>9[.]4[.]2</version>\n)", PACKAGING)
                    .replaceFirst("(\n {4}<scm>)", MODULES)
            ).write("core/pom.xml", CORE_POM).write("app/pom.xml", APP_POM).write(WORDS, WORDS_SOURCE)
            .write("core/src/main/java/org/sample/core/text/package-info.java", packageInfo("org.sample.core.text"))
            .write("app/src/main/java/org/sample/app/Greeting.java", GREETING)
            .write("app/src/main/java/org/sample/app/package-info.java", packageInfo("org.sample.app"));
        private static final Execution PLACED = CONSUMER.maven("structure_placed", COMPILE, GOAL);
        private static final Execution SUPPRESSED = CONSUMER.edit(
            WORDS, source -> source.replace(
                "public final class Words {",
                "@eu.ciechanowiec.airness.Justification(\"A word reader the core offers every module.\")\n"
                    + "@SuppressWarnings(\"AirnessClassLivesWithItsUsers\")\npublic final class Words {"
            )
        ).maven("structure_suppressed", COMPILE, GOAL);

        private static String packageInfo(String name) {
            return """
                /**
                 * Isolated consumer types used to exercise the inherited harness.
                 */
                @NullMarked
                package %s;

                import org.jspecify.annotations.NullMarked;
                """.formatted(name);
        }
    }
}

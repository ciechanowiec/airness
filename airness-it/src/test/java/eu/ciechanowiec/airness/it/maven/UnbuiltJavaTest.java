package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Java code the verification never compiles is named, wherever it sits: in a module only an inactive profile
 * declares, and in a directory no module claims.
 */
@Tag("maven")
@ResourceLock("maven")
class UnbuiltJavaTest {

    private static final String PACKAGING = "$1    <packaging>pom</packaging>\n";
    private static final String MODULES = "\n    <modules>\n        <module>service</module>\n    </modules>\n$1";
    private static final String PROFILE = """

            <profiles>
                <profile>
                    <id>tools</id>
                    <modules>
                        <module>tools</module>
                    </modules>
                </profile>
            </profiles>
        </project>
        """;

    private static final String CHILD_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>org.sample</groupId>
                <artifactId>consumer</artifactId>
                <version>9.4.2</version>
            </parent>

            <artifactId>%s</artifactId>
        </project>
        """;

    private static final String TOOL = """
        package org.sample.tools;

        public class Tool {
            public static void main(String[] args) {
                System.out.println(args.length);
            }
        }
        """;

    private static final String REPORT = """
        public class Report {
            public static void main(String[] args) {
                System.out.println(args.length);
            }
        }
        """;

    @Test
    void javaNoModuleOfTheBuildCompilesIsRefused() {
        assertEquals(1, Run.BUILD.status(), Run.BUILD::toString);
    }

    @Test
    void theRefusalNamesTheSourceOfAModuleOnlyAnInactiveProfileDeclares() {
        assertTrue(Run.BUILD.matches("tools/src/main/java/org/sample/tools/Tool[.]java"), Run.BUILD::toString);
    }

    @Test
    void theRefusalNamesASourceNoModuleClaims() {
        assertTrue(Run.BUILD.matches("scripts/Report[.]java"), Run.BUILD::toString);
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("unbuilt-java")
            .move("src", "service/src").edit(
                "pom.xml", pom -> pom.replaceFirst("(<version>9[.]4[.]2</version>\n)", PACKAGING)
                    .replaceFirst("(\n {4}<scm>)", MODULES).replace("</project>\n", PROFILE)
            ).write("service/pom.xml", CHILD_POM.formatted("service"))
            .write("tools/pom.xml", CHILD_POM.formatted("tools"))
            .write("tools/src/main/java/org/sample/tools/Tool.java", TOOL)
            .write("scripts/Report.java", REPORT);
        private static final Execution BUILD = CONSUMER.maven("unbuilt_java", "verify");
    }
}

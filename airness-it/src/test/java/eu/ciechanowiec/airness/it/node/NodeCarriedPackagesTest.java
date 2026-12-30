package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A module that depends on an npm package carrying others answers for those: one whose license file is a known text is
 * named under that license, and one nothing licenses fails the build until the module declares it.
 */
@Tag("node")
@ResourceLock("node")
class NodeCarriedPackagesTest {

    @Test
    void aCarriedPackageWithoutALicenseFailsAndNamesItsCarrierAndTheDeclarationToCommit() {
        assertAll(
            () -> assertNotEquals(0, Run.UNDECLARED.status(), Run.UNDECLARED::toString),
            () -> assertTrue(
                Run.UNDECLARED.matches(
                    "carried-bare, which @airness/fixture-carrier@1[.]0[.]0 carries at compiled/bare, declares no"
                        + " license"
                        + ".*src/main/embedded/@airness[+]fixture-carrier@1[.]0[.]0[+]compiled[+]bare[.]npm[.]license"
                ), Run.UNDECLARED::toString
            ),
            () -> assertFalse(
                Run.UNDECLARED.matches("carried-licensed, which"), "its license file is the MIT license word for word"
            )
        );
    }

    @Test
    void theDeclarationTheFindingAsksForAnswersIt() {
        assertEquals(0, Run.DECLARED.status(), Run.DECLARED::toString);
    }

    @Test
    void theNoticesNameTheCarriedPackagesWithTheirOwnTextsAndNoTestCase() {
        assertAll(
            Stream.concat(
                Stream.of(
                    "pkg:npm/carried-licensed[?]carried_by=%40airness/fixture-carrier%401[.]0[.]0"
                        + "&path=compiled/licensed",
                    "Copyright [(]c[)] 2020 Carried Author", "pkg:npm/carried-bare[?]carried_by=",
                    "SPDX-FileCopyrightText: 2021 Bare Author"
                ).map(line -> () -> assertTrue(Run.names(line), line)),
                Stream.of(() -> assertFalse(Run.names("carried-test-case"), "a test case ships in no product"))
            )
        );
    }

    /**
     * The module before and after it declares the package, built once.
     */
    private static final class Run {

        private static final String POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>

                <parent>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>airness-parent-node</artifactId>
                    <version>@AIRNESS_VERSION@</version>
                </parent>

                <groupId>org.sample</groupId>
                <artifactId>carrying</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>

                <properties>
                    <airness.package.root>org.sample</airness.package.root>
                </properties>
            </project>
            """;
        private static final String MANIFEST = """
            {
              "name": "carrying",
              "version": "1.0.0",
              "license": "MIT-0",
              "type": "module",
              "dependencies": {
                "@airness/fixture-carrier": "1.0.0"
              },
              "devDependencies": {
                "@airness/node": "@AIRNESS_VERSION@"
              }
            }
            """;
        private static final String DECLARATION
            = "SPDX-FileCopyrightText: 2021 Bare Author\nSPDX-License-Identifier: MIT\n";

        private static final String DECLARED_AT
            = "src/main/embedded/@airness+fixture-carrier@1.0.0+compiled+bare.npm.license";

        private static final Consumer CONSUMER = carrying();
        private static final Execution UNDECLARED = judged(CONSUMER, "node_carried_undeclared");
        private static final Execution DECLARED = judged(
            CONSUMER.write(DECLARED_AT, DECLARATION), "node_carried_declared"
        );

        static boolean names(String pattern) {
            return CONSUMER.fileMatches("target/airness/notices/THIRD-PARTY-NOTICES.txt", pattern);
        }

        private static Execution judged(Consumer consumer, String name) {
            return consumer.maven(
                name, "airness:node-gate@node-gate-npm-inventory",
                "airness:third-party-notices@airness-third-party-notices",
                "airness:npm-dependencies@airness-npm-dependencies"
            );
        }

        @SneakyThrows
        private static Consumer carrying() {
            Consumer carrying = Consumer.empty("node-carrying").copyFrom(Harness.fixture("node-library"), ".")
                .write("package.json", MANIFEST).version("package.json");
            NpmRegistry.shared().install(carrying);
            return carrying.write("pom.xml", PomEdits.ownMetadata(POM, "carrying")).initialize();
        }
    }
}

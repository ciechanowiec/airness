package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.ConsumerTemplate;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.PomEdits;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import java.nio.file.Path;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A third-party file a library packs travels with its license, and a product that shades the library names the file in
 * its notices and its SBOM, whether one build holds both or the product resolves the library from a repository.
 */
@Tag("repository")
@ResourceLock("repository")
class SiblingNoticesTest {

    private static final String CODEC = "codec[.]wasm";
    private static final String NOTICES = "target/airness/notices/THIRD-PARTY-NOTICES.txt";
    private static final String BOM = "target/bom.json";

    @Test
    void theReactorBuilds() {
        assertEquals(0, Run.BUILD.status(), Run.BUILD::toString);
    }

    @Test
    void theLibraryPacksTheDeclarationAndNoticesOfItsOwn() {
        assertAll(
            () -> assertTrue(Run.LIBRARY.matches("^codec[.]wasm[.]license$"), Run.LIBRARY::toString),
            () -> assertTrue(
                Run.LIBRARY.matches("^META-INF/licenses/org[.]sample[.]library/THIRD-PARTY-NOTICES[.]txt$"),
                Run.LIBRARY::toString
            ),
            () -> assertFalse(Run.LIBRARY.matches("^META-INF/THIRD-PARTY-NOTICES[.]txt$"), Run.LIBRARY::toString)
        );
    }

    @Test
    void theProductNamesTheFileOfTheLibraryItShades() {
        assertTrue(Run.REACTOR_NAMED, "the notices or the SBOM of the reactor build leave codec.wasm out");
    }

    @Test
    void theProductBuiltAloneNamesTheFileThePublishedLibraryDeclares() {
        assertEquals(0, Run.ALONE.status(), Run.ALONE::toString);
        assertTrue(bothName(), Run.ALONE::toString);
    }

    @Test
    void theFinishedArchivesAreAccepted() {
        assertEquals(0, Run.ACCEPT.status(), Run.ACCEPT::toString);
    }

    @Test
    void noticesThatLeaveTheFileOutAreRefused() {
        assertEquals(1, Run.REFUSED.status(), Run.REFUSED::toString);
        assertTrue(
            Run.REFUSED.matches("Third-party files the product packs and its notices do not name"),
            Run.REFUSED::toString
        );
    }

    private static boolean bothName() {
        return Run.PRODUCT.fileMatches(NOTICES, CODEC) && Run.PRODUCT.fileMatches(BOM, CODEC);
    }

    /**
     * The reactor of a library that packs a WebAssembly module and a product that shades it, and its builds, run once,
     * when the first test reaches them.
     */
    private static final class Run {

        private static final String POM = "pom.xml";
        private static final String ONLY = "-pl";
        private static final String CONTENT = "airness:artifact-content";
        private static final String CODEC_LICENSE = """
            SPDX-FileCopyrightText: 2026 Codec Authors
            SPDX-License-Identifier: Apache-2.0
            """;
        private static final String SHADE = """

                <dependencies>
                    <dependency>
                        <groupId>org.sample</groupId>
                        <artifactId>library</artifactId>
                        <version>${library.version}</version>
                    </dependency>
                </dependencies>

                <build>
                    <plugins>
                        <plugin>
                            <groupId>org.apache.maven.plugins</groupId>
                            <artifactId>maven-shade-plugin</artifactId>
                            <executions>
                                <execution>
                                    <id>repackage</id>
                                    <goals>
                                        <goal>shade</goal>
                                    </goals>
                                    <configuration>
                                        <createDependencyReducedPom>false</createDependencyReducedPom>
                                        <transformers>
                                            <transformer implementation="org.apache.maven.plugins.shade.\
            resource.ManifestResourceTransformer"/>
                                        </transformers>
                                    </configuration>
                                </execution>
                            </executions>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;

        private static final Consumer REACTOR = reactor();
        private static final Consumer PRODUCT = Consumer.copy("sibling-notices/product");
        private static final Execution BUILD = built();
        private static final Execution LIBRARY = RepositoryFixtures.listing(
            REACTOR, "sibling_library", "library/target/library-9.4.2.jar"
        );
        private static final boolean REACTOR_NAMED = bothName();
        private static final Execution ALONE = REACTOR.maven(
            "sibling_alone", ONLY, "product", "clean", "verify", "-DskipTests"
        );
        private static final Execution ACCEPT = REACTOR.maven("sibling_accept", ONLY, "product", CONTENT);
        private static final Execution REFUSED = refused();

        // The notices of the product, told that the file they name holds other bytes, since its digest names a file.
        private static Execution refused() {
            PRODUCT.edit(
                "target/airness/notices/components.json",
                components -> components.replaceAll("(\"fileDigest\" : \")[0-9a-f]{64}", "$1" + "0".repeat(64))
            );
            return REACTOR.maven("sibling_refused", ONLY, "product", CONTENT);
        }

        @SneakyThrows
        private static Consumer reactor() {
            Consumer reactor = Consumer.copy("sibling-notices").copyFrom(ConsumerTemplate.directory(), "library");
            Harness.delete(reactor.directory().resolve("src"));
            Harness.delete(reactor.directory().resolve("library/.git"));
            return reactor.edit(POM, Run::aggregating)
                .edit("library/pom.xml", pom -> renamed(pom, "library"))
                .copyFrom(Harness.fixture("document-binaries/module.wasm"), "library/src/main/resources/codec.wasm")
                .write("library/src/main/resources/codec.wasm.license", CODEC_LICENSE);
        }

        // The product is a copy of the template beneath the reactor, whose repository goes with the reactor's own.
        @SneakyThrows
        private static Execution built() {
            Path repository = PRODUCT.directory().resolve(".git");
            Harness.delete(repository);
            PRODUCT.edit(POM, pom -> renamed(pom, "product"))
                .edit(POM, pom -> PomEdits.declareProperty(pom, "library.version", "9.4.2"))
                .edit(POM, pom -> ConsumerSteps.replaceFirst(pom, "</project>\n", SHADE));
            return REACTOR.maven("sibling_build", "clean", "install", "-DskipTests");
        }

        private static String renamed(String pom, String name) {
            return ConsumerSteps.replaceFirst(
                pom, "<artifactId>consumer</artifactId>", "<artifactId>" + name + "</artifactId>"
            );
        }

        private static String aggregating(String pom) {
            return ConsumerSteps.replaceFirst(
                pom, "<version>9.4.2</version>",
                "<version>9.4.2</version><packaging>pom</packaging>"
                    + "<modules><module>library</module><module>product</module></modules>"
            );
        }
    }
}

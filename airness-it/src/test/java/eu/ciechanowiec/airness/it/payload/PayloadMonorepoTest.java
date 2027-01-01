package eu.ciechanowiec.airness.it.payload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A repository with a Payload module holds the same managed files whichever of its modules a build starts in, one that
 * inherits another parent and so declares nothing of Payload included.
 */
@Tag("payload")
@ResourceLock("payload")
class PayloadMonorepoTest {

    private static final String POM = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>@PARENT@</artifactId>
                <version>@AIRNESS_VERSION@</version>
                <relativePath/>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>@NAME@</artifactId>
            <version>1.0.0</version>
            <packaging>@PACKAGING@</packaging>
        @MODULES@
            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;
    private static final String MANIFEST = """
        {"name": "site", "version": "1.0.0", "private": true}
        """;
    private static final String CHECK = "airness:assets-check";
    private static final String SYNC = "airness:assets-sync";

    @Test
    void aBuildStartedBesideAPayloadRootChecksAndWritesWhatTheFullBuildDoes() {
        Consumer repository = Consumer.empty("payload-root-monorepo")
            .write("pom.xml", pom("airness-parent-payload", "site", "pom", "shop"))
            .write("shop/pom.xml", pom("airness-parent-spring-boot", "shop", "jar", ""))
            .write("package.json", MANIFEST);
        assertAgreement(repository, "payload_root", "shop");
    }

    @Test
    void aGenericRootChecksAndWritesTheFilesOfItsPayloadModule() {
        Consumer repository = Consumer.empty("payload-module-monorepo")
            .write("pom.xml", pom("airness-parent", "platform", "pom", "cms"))
            .write("cms/pom.xml", pom("airness-parent-payload", "cms", "pom", ""))
            .write("cms/package.json", MANIFEST);
        assertAgreement(repository, "payload_module", "cms");
        assertTrue(
            repository.fileMatches("cms/eslint.config.mjs", "@airness/node/eslint-layered"),
            "the root wrote the configuration of the node layer alone"
        );
    }

    // The files a sync of the whole repository wrote pass the check of either start, and a sync of the module alone
    // changes none of them.
    private static void assertAgreement(Consumer repository, String id, String module) {
        repository.write("AGENTS.md", "# Instructions\n").initialize().prepare(id + "_sync", SYNC)
            .commit("test(payload): create a repository of several modules");
        assertPasses(repository.maven(id + "_full", CHECK));
        assertPasses(repository.maven(id + "_narrowed", "-pl", module, CHECK));
        repository.prepare(id + "_narrowed_sync", "-pl", module, SYNC);
        Execution changed = repository.run(id + "_changed", List.of("git", "status", "--porcelain"));
        assertEquals(List.of(), changed.lines(), changed::toString);
    }

    private static void assertPasses(Execution run) {
        assertEquals(0, run.status(), run::toString);
    }

    private static String pom(String parent, String name, String packaging, String module) {
        String modules = module.isEmpty() ? "" : "\n    <modules>\n        <module>" + module
            + "</module>\n    </modules>\n";
        return PomEdits.ownMetadata(
            POM.replace("@PARENT@", parent).replace("@NAME@", name).replace("@PACKAGING@", packaging)
                .replace("@MODULES@\n", modules + "\n"), name
        );
    }
}

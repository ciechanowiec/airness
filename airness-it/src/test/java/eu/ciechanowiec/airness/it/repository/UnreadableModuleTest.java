package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A module no aggregator lists still decides the managed files at the root, so a build that cannot read it says so,
 * and a sync writes nothing rather than taking the module's layers out of the root's files.
 */
@Tag("repository")
@ResourceLock("repository")
class UnreadableModuleTest {

    private static final String SYNC = "airness:assets-sync";
    private static final String CHECK = "airness:assets-check";
    // The parents this fixture needs are installed, and the one it lacks is published nowhere.
    private static final String OFFLINE = "--offline";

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
            <packaging>pom</packaging>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;

    private static final String SAMPLE = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>
            <parent>
                <groupId>org.absent</groupId>
                <artifactId>absent</artifactId>
                <version>1</version>
            </parent>
            <artifactId>sample</artifactId>
        </project>
        """;

    @Test
    void aSyncWritesNothingWhileAModuleCannotBeRead() {
        Consumer repository = repository("unreadable-module");
        repository.edit("site/pom.xml", pom -> pom.replaceFirst("<version>[^<]*</version>", "<version>0.0.1</version>"))
            .commit("test(it): inherit a parent nobody published");

        Execution checked = repository.maven("unreadable_module_check", OFFLINE, CHECK);
        assertTrue(checked.matches("Left out site/pom[.]xml, .* because Maven cannot build"), checked::toString);

        Execution synced = repository.maven("unreadable_module_sync", OFFLINE, SYNC);
        assertNotEquals(0, synced.status(), synced::toString);
        assertTrue(synced.matches("Wrote no managed file, .* site/pom[.]xml"), synced::toString);
        assertUnchanged(repository, "unreadable_module_changed");
    }

    @Test
    void aSampleWithAParentOfAnotherProjectOnlyWarns() {
        Consumer repository = repository("unreadable-sample");
        repository.write("docs/sample/pom.xml", SAMPLE).commit("docs(it): show a project file of another team");

        Execution synced = repository.maven("unreadable_sample_sync", OFFLINE, SYNC);
        assertEquals(0, synced.status(), synced::toString);
        assertTrue(synced.matches("Left out docs/sample/pom[.]xml"), synced::toString);
        assertUnchanged(repository, "unreadable_sample_changed");
    }

    private static void assertUnchanged(Consumer repository, String id) {
        Execution changed = repository.run(id, List.of("git", "status", "--porcelain"));
        assertEquals(List.of(), changed.lines(), changed::toString);
    }

    private static Consumer repository(String name) {
        return Consumer.empty(name).write("pom.xml", pom("airness-parent", "platform"))
            .write("site/pom.xml", pom("airness-parent-node", "site"))
            .write("site/package.json", "{\"name\": \"site\", \"version\": \"1.0.0\", \"private\": true}\n")
            .write("AGENTS.md", "# Instructions\n").initialize().prepare(name + "_setup", SYNC)
            .commit("test(it): create a repository with a module no aggregator lists");
    }

    private static String pom(String parent, String name) {
        return PomEdits.ownMetadata(POM.replace("@PARENT@", parent).replace("@NAME@", name), name);
    }
}

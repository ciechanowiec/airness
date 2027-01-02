package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A build of one module reads the repository by the settings of the root project, which a module that inherits an
 * Airness parent directly does not inherit, so its verdict on the files of the root is the one of the full build.
 */
@Tag("repository")
@ResourceLock("repository")
class RootSettingsTest {

    @Test
    void theRepositoryChecksPassInABuildOfEveryModule() {
        assertEquals(0, Run.FULL.status(), Run.FULL::toString);
    }

    @Test
    void aBuildOfOneModulePassesItsTests() {
        assertEquals(0, Run.TESTED.status(), Run.TESTED::toString);
    }

    @Test
    void aBuildOfOneModuleLeavesOutWhatTheRootExcludes() {
        assertEquals(0, Run.NARROWED.status(), Run.NARROWED::toString);
        assertTrue(
            Run.NARROWED.matches("Typography exemption docs/dashes[.]txt left 1 file"), Run.NARROWED::toString
        );
    }

    @Test
    void aBuildStartedInsideTheModuleLeavesOutWhatTheRootExcludes() {
        assertEquals(0, Run.INSIDE.status(), Run.INSIDE::toString);
    }

    @Test
    void aSyncAndAnInitializationOfOneModuleLeaveTheFilesTheRootTookOver() {
        assertEquals(List.of(), Run.CHANGED.lines(), Run.CHANGED::toString);
    }

    @Test
    void theClosingStepOfAModuleLeavesOutWhatTheRootDeclaresGenerated() {
        assertEquals(0, Run.CLOSED.status(), Run.CLOSED::toString);
        assertTrue(Run.CLOSED.matches("Node suppressions in force: 0 of 2 allowed"), Run.CLOSED::toString);
    }

    @Test
    void aModuleRefusesADenialOfAFileTheRootDeclaresGeneratedAndItsSyncRemovesIt() {
        assertEquals(1, Run.DENYING.status(), Run.DENYING::toString);
        assertTrue(Run.DENYING.matches("docs/generated[.]json"), Run.DENYING::toString);
        assertEquals(List.of(), Run.REPAIRED.lines(), Run.REPAIRED::toString);
    }

    @Test
    void aBuildOfOneModuleStillJudgesEveryOtherFileOfTheRoot() {
        assertEquals(1, Run.DEPARTING.status(), Run.DEPARTING::toString);
        assertTrue(Run.DEPARTING.matches("docs/other[.]txt"), Run.DEPARTING::toString);
    }

    /**
     * The repository and its builds, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final String POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>

                <parent>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>airness-parent</artifactId>
                    <version>@AIRNESS_VERSION@</version>
                    <relativePath/>
                </parent>

                <groupId>org.sample</groupId>
                <artifactId>platform</artifactId>
                <version>9.4.2</version>
                <packaging>pom</packaging>

                <modules>
                    <module>service</module>
                    <module>web</module>
                </modules>

                <properties>
                    <airness.package.root>org.sample</airness.package.root>
                    <airness.assets.unmanaged>.gitattributes, @SCAFFOLD@</airness.assets.unmanaged>
                    <airness.generated.files>docs/generated.json, web/src/client.ts</airness.generated.files>
                    <airness.typography.excludes>docs/dashes.txt</airness.typography.excludes>
                </properties>
            </project>
            """;
        private static final String WEB = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>

                <parent>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>airness-parent-node</artifactId>
                    <version>@AIRNESS_VERSION@</version>
                    <relativePath/>
                </parent>

                <groupId>org.sample</groupId>
                <artifactId>web</artifactId>
                <version>9.4.2</version>
                <packaging>pom</packaging>

                <properties>
                    <airness.package.root>org.sample</airness.package.root>
                </properties>
            </project>
            """;
        // A file only mvn airness:assets-init creates, in a repository with node projects.
        private static final String SCAFFOLD = ".github/workflows/verify-full.yml";
        private static final String MANIFEST = "{\"name\": \"web\", \"version\": \"1.0.0\", \"private\": true}\n";
        // One suppression more than a small code base may hold.
        private static final String CLIENT = "// eslint-disable-next-line no-console -- generated\nconsole.log(1);\n"
            .repeat(3);
        private static final String DASH = Character.toString(0x2014);
        private static final String PROSE = "A dash " + DASH + " in prose\n";
        // Tabs, a key given twice and an em dash, each of which a check refuses in a file nobody generates.
        private static final String GENERATED = "{\n\t\"key\": 1,\n\t\"key\": \"" + DASH + "\"\n}\n";
        private static final String AGENT_SETTINGS = ".claude/settings.json";
        // The root took .gitattributes over, so the project may deny its edits.
        private static final String DENIAL = """
            {
              "permissions": {
                "deny": [
                  "Edit(.gitattributes)"
                ]
              }
            }
            """;
        private static final String ONLY = "-pl";
        private static final String MODULE = "service";
        private static final String[] CHECKS = {
            "airness:assets-check", "airness:typography", "airness:indentation", "airness:editorconfig",
            "airness:data-files", "airness:owned-file-denial"
        };

        private static final Consumer REPOSITORY = repository();
        private static final Execution FULL = REPOSITORY.maven("root_settings_full", CHECKS);
        private static final Execution TESTED = REPOSITORY.maven("root_settings_tested", ONLY, MODULE, "test");
        private static final Execution NARROWED = REPOSITORY.maven("root_settings_narrowed", narrowed(ONLY, MODULE));
        private static final Execution INSIDE = REPOSITORY.maven(
            "root_settings_inside", narrowed("--file", "service/pom.xml")
        );
        private static final Execution CLOSED = REPOSITORY.maven(
            "root_settings_closed", ONLY, "web", "airness:tree-snapshot", "airness:module-complete"
        );
        private static final Execution CHANGED = REPOSITORY
            .prepare("root_settings_sync", ONLY, MODULE, "airness:assets-sync")
            .prepare("root_settings_init", ONLY, MODULE, "airness:assets-init")
            .run("root_settings_changed", List.of("git", "status", "--porcelain"));
        private static final Execution DENYING = REPOSITORY
            .edit(AGENT_SETTINGS, text -> text.replace("[\n", "[\n      \"Edit(docs/generated.json)\",\n"))
            .maven("root_settings_denying", ONLY, MODULE, "airness:owned-file-denial");
        private static final Execution REPAIRED = REPOSITORY
            .prepare("root_settings_repair", ONLY, MODULE, "airness:assets-sync")
            .run("root_settings_repaired", List.of("git", "status", "--porcelain"));
        private static final Execution DEPARTING = REPOSITORY.write("docs/other.txt", PROSE)
            .maven("root_settings_departing", ONLY, MODULE, "airness:typography");

        private static String[] narrowed(String option, String value) {
            return Stream.concat(
                Stream.of(option, value), Stream.of(CHECKS)
            ).toArray(String[]::new);
        }

        // The harness asks for a module's artifact to be named after its directory.
        private static String named(String pom) {
            return ConsumerSteps.replaced(pom, "<artifactId>consumer<", "<artifactId>service<");
        }

        private static Consumer repository() {
            return Consumer.copy("root-settings").move("pom.xml", "service/pom.xml").move("src", "service/src")
                .edit("service/pom.xml", Run::named)
                .write("pom.xml", PomEdits.ownMetadata(POM.replace("@SCAFFOLD@", SCAFFOLD), "platform"))
                .write("web/pom.xml", PomEdits.ownMetadata(WEB, "web")).write("web/package.json", MANIFEST)
                .prepare("root_settings_setup", "airness:assets-sync").write("web/src/client.ts", CLIENT)
                .edit(".gitattributes", attributes -> attributes + "*.quote text\n")
                .write("docs/dashes.txt", PROSE).write("docs/generated.json", GENERATED)
                .write(AGENT_SETTINGS, DENIAL)
                .commit("test(it): keep files only the root excludes", "The module inherits nothing from the root.");
        }
    }
}

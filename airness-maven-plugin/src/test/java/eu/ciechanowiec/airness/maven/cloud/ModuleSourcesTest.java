package eu.ciechanowiec.airness.maven.cloud;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An argument has the value of a variable only where the module's text sets it to that variable and nothing more.
 */
class ModuleSourcesTest {

    private static final String ARGUMENT = "engine_version";
    private static final String VARIABLE = "release";

    private static boolean whole(String... texts) {
        return new ModuleSources(Map.of("", List.of(texts))).whole("", ARGUMENT, VARIABLE);
    }

    @Test
    void acceptsEverySpellingOfAVariableAlone() {
        assertEquals(
            List.of(),
            Stream.of(
                "engine_version = var.release", "  engine_version      = var.release # the release",
                "engine_version = var.release // the release", "engine_version = var.release /* the release */",
                "engine_version = \"${var.release}\"", "{\"engine_version\": \"${var.release}\"}",
                "engine_version = var.release\nengine_version = \"17\"\nengine_version = var.release_other"
            ).filter(text -> !whole(text)).toList()
        );
    }

    @Test
    void refusesAnExpressionThatDoesMoreOrThatTheTextDoesNotShow() {
        assertEquals(
            List.of(),
            Stream.of(
                "engine_version = \"18.${var.release}\"", "engine_version = split(\".\", var.release)[0]",
                "engine_version = var.release ? \"18\" : \"17\"", "engine_version = !var.release",
                "engine_version = var.release.major", "{\"engine_version\": \"18.${var.release}\"}",
                "engine_version = join(\n  var.release\n)", "# engine_version = var.release",
                "other_engine_version = var.release", "engine_version = var.release_other", ""
            ).filter(ModuleSourcesTest::whole).toList()
        );
    }

    @Test
    void refusesAnArgumentTheModuleSetsInBothWays() {
        assertFalse(whole("engine_version = var.release", "engine_version = \"18.${var.release}\""));
    }

    @Test
    @SneakyThrows
    void findsTheModulesOpentofuInstalled(@TempDir Path root) {
        Path live = Files.createDirectories(root.resolve("live/.terraform/modules")).resolve("modules.json");
        Files.writeString(
            live, """
                {"Modules": [
                  {"Key": "", "Source": "", "Dir": "."},
                  {"Key": "db", "Source": "../db", "Dir": "../db"},
                  {"Key": "db.gone", "Source": "./gone", "Dir": "../db/gone"}
                ]}
                """
        );
        Files.writeString(root.resolve("live/main.tf"), "engine_version = \"18.${var.release}\"\n");
        Files.writeString(
            Files.createDirectory(root.resolve("db")).resolve("main.tf"), "engine_version = var.release\n"
        );
        Files.writeString(root.resolve("db/notes.txt"), "engine_version = \"18.${var.release}\"\n");
        ModuleSources sources = ModuleSources.of(root.resolve("live"));
        assertAll(
            () -> assertFalse(sources.whole("", ARGUMENT, VARIABLE)),
            () -> assertTrue(sources.whole("db", ARGUMENT, VARIABLE)),
            () -> assertFalse(sources.whole("db.gone", ARGUMENT, VARIABLE)),
            () -> assertFalse(sources.whole("other", ARGUMENT, VARIABLE)),
            () -> assertTrue(
                ModuleSources.of(root.resolve("db")).whole("", ARGUMENT, VARIABLE),
                "a root without calls has no manifest"
            )
        );
    }
}

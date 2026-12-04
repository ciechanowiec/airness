package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * An {@code .npmrc} value is read as npm's {@code ini} parser reads it, in every spelling npm and a person write.
 */
class NpmrcLinesTest {

    @ParameterizedTest
    @CsvSource(
        delimiter = '|', quoteCharacter = '`', value = {
            "\"abc==\"|abc==", "'single # kept'|single # kept", "https://npm.corp/ # mirror|https://npm.corp/",
            "https://npm.corp/;mirror|https://npm.corp/", "a\\#b|a#b", "a\\;b|a;b", "a\\\\b|a\\b", "a\\xb|a\\xb",
            "a\\|a\\", "\"broken|\"broken", "\"not json \\q\"|\"not json \\q\"", "\"line\\nbreak\"|`line\nbreak`",
            "  plain  |plain", "\"quoted\" # and commented|\"quoted\""
        }
    )
    void readsAValueAsNpmIniReadsIt(String written, String read) {
        assertEquals(read, NpmrcLines.value(written));
    }

    @Test
    @SneakyThrows
    void readsEverySettingAndNoComment(@TempDir Path directory) {
        Path npmrc = Files.writeString(
            directory.resolve(".npmrc"),
            """
                # registry=https://commented.example/
                ; strict-ssl=false
                registry = "https://npm.corp/"
                @scope:registry=https://scope.corp/ # mirror
                //npm.corp/:_authToken="abc=="

                =no key
                """
        );
        assertEquals(
            List.of(
                Map.entry("registry", "https://npm.corp/"), Map.entry("@scope:registry", "https://scope.corp/"),
                Map.entry("//npm.corp/:_authToken", "abc==")
            ),
            NpmrcLines.settings(npmrc).toList()
        );
        assertEquals(List.of(), NpmrcLines.settings(directory.resolve("absent")).toList());
    }
}

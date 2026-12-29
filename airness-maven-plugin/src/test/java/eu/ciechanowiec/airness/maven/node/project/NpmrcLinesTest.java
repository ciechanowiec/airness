package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * An {@code .npmrc} value is read as pnpm 12 reads it, in every spelling npm and a person write.
 */
class NpmrcLinesTest {

    // The node gates read an .npmrc too, and are held to the same file, so the two never read one configuration as two.
    @SneakyThrows
    static Stream<Arguments> values() {
        return new ObjectMapper().readTree(Path.of("src/test/resources/npmrc-values.json").toFile()).valueStream()
            .map(entry -> Arguments.of(entry.path("written").asText(), entry.path("read").asText()));
    }

    @ParameterizedTest
    @MethodSource("values")
    void readsAValueAsPnpmReadsIt(String written, String read) {
        assertEquals(read, NpmrcLines.value(written));
    }

    @SneakyThrows
    static Stream<Arguments> files() {
        return new ObjectMapper().readTree(Path.of("src/test/resources/npmrc-files.json").toFile()).valueStream()
            .map(
                entry -> Arguments.of(
                    entry.path("case").asText(), entry.path("text").asText(),
                    entry.path("settings").propertyStream()
                        .map(setting -> Map.entry(setting.getKey(), setting.getValue().asText())).toList()
                )
            );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("files")
    @SneakyThrows
    void readsTheLinesOfAFileAsPnpmReadsThem(
        String name, String text, List<Map.Entry<String, String>> settings, @TempDir Path directory
    ) {
        Path npmrc = Files.writeString(directory.resolve(".npmrc"), text);
        assertEquals(settings, NpmrcLines.settings(npmrc).toList(), name);
    }

    @Test
    @SneakyThrows
    void readsEverySettingAndNoComment(@TempDir Path directory) {
        Path npmrc = Files.writeString(
            directory.resolve(".npmrc"),
            """
                # registry=https://commented.example/
                ; strict-ssl=false
                "registry" = "https://npm.corp/"
                @scope:registry=https://scope.corp/ # mirror
                //npm.corp/:_authToken="abc=="

                =no key
                """
        );
        assertEquals(
            List.of(
                Map.entry("registry", "https://npm.corp/"), Map.entry(
                    "@scope:registry", "https://scope.corp/ # mirror"
                ),
                Map.entry("//npm.corp/:_authToken", "abc==")
            ),
            NpmrcLines.settings(npmrc).toList()
        );
        assertEquals(List.of(), NpmrcLines.settings(directory.resolve("absent")).toList());
    }
}

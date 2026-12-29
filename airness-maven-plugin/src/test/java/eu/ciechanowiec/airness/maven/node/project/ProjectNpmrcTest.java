package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A committed {@code .npmrc} names registries in one plain form and holds nothing else.
 */
class ProjectNpmrcTest {

    private static final String REFUSED = " is neither a comment nor registry=<url> or @scope:registry=<url> with a"
        + " plain https address; move any other setting to the user's .npmrc";

    @TempDir
    private Path directory;

    @ParameterizedTest
    @ValueSource(
        strings = {
            "", " \t", "# strict-ssl=false", "; cafile=ca.pem", "#\twith a tab, żółć and \u00A0", "  # indented",
            "registry=https://registry.npmjs.org/",
            "registry = https://npm.corp:8443/api/npm/npm-virtual", "@corp:registry=https://npm.corp/team_a/~x/",
            "@airness:registry=http://127.0.0.1:4873/", "registry=http://localhost:4873",
            "registry=https://npm.corp/My%20Team/", "registry=http://[::1]:4873/",
            "registry=https://registry.npmjs.org/\r", "# comment\r", "\r"
        }
    )
    void acceptsCommentsAndPlainlyWrittenRegistries(String line) {
        assertEquals(List.of(), this.problems(line + "\n"));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            // The certificate check, an authority, a proxy and credentials, in any spelling.
            "strict-ssl=false", "strict-ssl=true", "cafile=ca.pem", "ca[]=x", "//npm.corp/:cafile=ca.pem",
            "https-proxy=http://proxy.corp:3128", "//npm.corp/:_authToken=abc", "_auth=abc",
            // A name or an address that another reader completes, decodes or trims.
            "${X}strict-ssl=false", "c${X}a=x", "registry=https://${HOST}/", "\"registry\"=https://npm.corp/",
            "registry='https://npm.corp/'", "\uFEFFcafile=ca.pem", "\uFEFFregistry=https://npm.corp/",
            "\u00A0cafile=ca.pem", "registry=https://npm.corp/\u2028", "registry=https://npm.corp/\rcafile=ca.pem",
            // A comment whose rest another reader takes for a line of its own.
            "# note\rcafile=ca.pem", "# note\u2028cafile=ca.pem", "# note\u0085cafile=ca.pem",
            "; note\u000Bcafile=ca.pem",
            "# note\u001Ccafile=ca.pem",
            // An address that is not plain https, or carries more than a place.
            "registry=http://npm.corp/", "registry=HTTP://npm.corp/", "registry=http:/npm.corp/",
            "registry=http://localhost.evil.example/", "registry=http://127.0.0.1.evil.example/",
            "registry=http://127.0.0.1@evil.example/", "registry=https://user:word@npm.corp/",
            "registry=https://npm.corp/?token=abc", "registry=https://npm.corp/#abc",
            "registry=https://npm.corp/ # note",
            "registry=npm.corp", "registry=https://nexus_npm.corp/", "registry=https://npm.corp/100%/", "registry=",
            "registry", "legacy-peer-deps=true"
        }
    )
    void refusesEveryOtherLineByItsNumberAlone(String line) {
        assertEquals(
            List.of("line 2" + REFUSED), this.problems("registry=https://npm.corp/\n" + line + "\n# end\n")
        );
    }

    @Test
    void refusesAByteOrderMarkBeforeTheFirstLine() {
        assertEquals(List.of("line 1" + REFUSED), this.problems("\uFEFFregistry=https://npm.corp/\n"));
    }

    @Test
    @SneakyThrows
    void failsOnAFileThatIsNoText() {
        Path npmrc = Files.write(this.directory.resolve(".npmrc"), new byte[] {'#', (byte) 0xFF, '\n'});
        assertThrows(UncheckedIOException.class, () -> ProjectNpmrc.problems(npmrc), "an unread line is no passed one");
    }

    @SneakyThrows
    private List<String> problems(String text) {
        return ProjectNpmrc.problems(Files.writeString(this.directory.resolve(".npmrc"), text));
    }
}

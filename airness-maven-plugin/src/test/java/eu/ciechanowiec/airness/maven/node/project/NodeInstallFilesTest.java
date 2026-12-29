package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class NodeInstallFilesTest {

    private static final String NPMRC = NodeInstallFiles.NPMRC;
    private static final String WORKSPACE = PnpmWorkspace.FILE;
    private static final String CERTIFICATE = " turns the registry's certificate check off";
    private static final String ELSEWHERE
        = " names registries in place of .npmrc; name each there, as registry=<url> or"
            + " @scope:registry=<url>";

    @TempDir
    private Path module;

    @ParameterizedTest
    @ValueSource(strings = {"package-lock.json", "npm-shrinkwrap.json", "yarn.lock", "bun.lock", "bun.lockb"})
    void refusesEveryLockfilePnpmNeverReads(String lockfile) {
        assertEquals(
            List.of("web/" + lockfile + " is a lockfile pnpm never reads; remove it"),
            this.offences("web/" + lockfile, "")
        );
    }

    @Test
    void acceptsPnpmsOwnLockfile() {
        assertEquals(List.of(), this.offences("pnpm-lock.yaml", "lockfileVersion: '9.0'"));
    }

    @Test
    void refusesAnNpmrcThatHoldsMoreThanRegistries() {
        List<String> offences = this.offences("web/.npmrc", "registry=https://npm.corp/\nstrict-ssl=false\n");
        assertEquals(1, offences.size());
        assertTrue(offences.getFirst().startsWith("web/.npmrc: line 2 "));
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {"web/.Npmrc|.npmrc", "Pnpm-Workspace.yaml|pnpm-workspace.yaml", "PNPM-LOCK.YAML|pnpm-lock.yaml",
            "Package.json|package.json", "pnpm-workſpace.yaml|pnpm-workspace.yaml"}
    )
    void refusesAFilePnpmReadsOnlyWhereNamesFoldLetters(String written, String name) {
        assertEquals(
            List.of(written + " is opened as " + name + " on some systems; rename it to that"),
            new NodeInstallFiles(this.module, List.of(this.module.resolve(written))).findings().stream()
                .map(Findings::offences).flatMap(List::stream).toList()
        );
    }

    @Test
    void acceptsAnNpmrcOfRegistriesAlone() {
        assertEquals(List.of(), this.offences(NPMRC, "@airness:registry=http://127.0.0.1:4873/\n"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "0", "no", "\"false\""})
    void refusesAWorkspaceThatTurnsTheCertificateCheckOff(String value) {
        List<String> offences = this.offences(WORKSPACE, "strictSsl: " + value + "\n");
        assertEquals(1, offences.size());
        assertTrue(offences.getFirst().endsWith(CERTIFICATE));
    }

    @Test
    void refusesTheSameSettingsInTheWorkspaceFile() {
        assertEquals(
            List.of(
                WORKSPACE + ": strictSsl false" + CERTIFICATE,
                WORKSPACE + ": registry" + ELSEWHERE
            ),
            this.offences(WORKSPACE, "strictSsl: false\nregistry: http://registry.example.invalid/\n")
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"httpProxy", "httpsProxy", "proxy", "noProxy", "noproxy"})
    void refusesAProxyTheWorkspaceFileNamesWithoutQuotingIt(String key) {
        assertEquals(
            List.of(
                WORKSPACE + ": " + key + " routes the requests to a registry through a proxy; name it in the user's"
                    + " .npmrc instead"
            ), this.offences(WORKSPACE, key + ": http://proxy.corp:3128/\n")
        );
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "registry: https://npm.corp/", "registry: http://npm.corp/", "registries: {default: 'https://npm.corp/'}",
            "registries: {'@corp': 'https://npm.corp/'}", "registries: {'https://npm.corp/': {scopes: ['@corp']}}",
            "namedRegistries: {corp: 'https://npm.corp/'}", "\"registries\":"
        }
    )
    void refusesARegistryTheWorkspaceFileNamesInEveryForm(String setting) {
        String key = setting.substring(0, setting.indexOf(':')).replace("\"", "");
        assertEquals(
            List.of("web/" + WORKSPACE + ": " + key + ELSEWHERE), this.offences("web/" + WORKSPACE, setting + "\n")
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "\"true\"", "TRUE", "yes", "1", "", "false", "no", "off"})
    void refusesALockfileTakenOnTrust(String value) {
        assertEquals(
            List.of(
                WORKSPACE + ": trustLockfile lets the lockfile name any tarball for a package; remove it"
            ), this.offences(WORKSPACE, "trustLockfile: " + value + "\n")
        );
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {"pnprServer: https://npm.corp/|lets the server it names check the lockfile in place of the registry",
            "gitBranchLockfile: true|installs from a lockfile of the branch, which no check reads",
            "gitBranchLockfile: false|installs from a lockfile of the branch, which no check reads",
            "mergeGitBranchLockfiles: true|installs from the lockfiles of every branch, which no check reads",
            "mergeGitBranchLockfilesBranchPattern: main"
                + "|installs from the lockfiles of every branch, which no check reads",
            "sharedWorkspaceLockfile: false|lets a member install from a lockfile of its own, which no check reads",
            "lockfileDir: ../shared|installs from a lockfile in another directory, which no check reads"}
    )
    void refusesAWorkspaceThatInstallsFromALockfileNoCheckReads(String setting, String effect) {
        String key = setting.substring(0, setting.indexOf(':'));
        assertEquals(
            List.of(WORKSPACE + ": " + key + " " + effect + "; remove it"), this.offences(WORKSPACE, setting + "\n")
        );
    }

    @Test
    void readsTheWorkspaceSettingsFromTheWorkspaceFileAlone() {
        assertEquals(List.of(), this.offences(WORKSPACE, "packages: [web]\nstrictSsl: true\n"));
    }

    @Test
    void readsNoOtherFile() {
        assertEquals(List.of(), this.offences("notes.txt", "strict-ssl=false\n"));
        assertEquals(List.of(), this.offences("other.yaml", "trustLockfile: true\nregistry: https://npm.corp/\n"));
    }

    @SneakyThrows
    private List<String> offences(String name, String content) {
        Path file = this.module.resolve(name);
        Files.createDirectories(file.resolveSibling(""));
        Files.writeString(file, content);
        return new NodeInstallFiles(this.module, List.of(file)).findings().stream()
            .map(Findings::offences)
            .flatMap(List::stream)
            .toList();
    }
}

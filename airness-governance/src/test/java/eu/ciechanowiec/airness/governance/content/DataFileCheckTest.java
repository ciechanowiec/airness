package eu.ciechanowiec.airness.governance.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class DataFileCheckTest {

    private static final String JSON = "JSON files";
    private static final String YAML = "YAML files";
    private static final String COMMENTED = """
        {
          // why the setting is there
          "strict": true,
        }
        """;
    private static final String REPEATED_JSON = """
        {
          "name": "app",
          "name": "other"
        }
        """;
    private static final String REPEATED_YAML = """
        name: Build
        name: Release
        """;

    private static List<String> offences(Path root, String verdict, List<String> generated) {
        return Verdicts.offences(new DataFileCheck(root, generated).findings(), verdict);
    }

    @Test
    void namesEachFileWithTheLineAndTheRepeatedKey() {
        Path root = new GitFixture("data-files-repeated")
            .write("package.json", REPEATED_JSON)
            .write(".github/workflows/ci.yml", REPEATED_YAML)
            .write("compose.YAML", "services:\n  app: *app\n")
            .root();
        assertEquals(
            List.of("package.json:3: duplicate key \"name\", first given at line 2"), offences(root, JSON, List.of())
        );
        assertEquals(
            List.of(
                ".github/workflows/ci.yml:2: duplicate key \"name\", first given at line 1",
                "compose.YAML:2: found undefined alias app"
            ),
            offences(root, YAML, List.of()).stream().sorted().toList()
        );
    }

    @Test
    void readsCommentsWhereTheToolAcceptsThemAndRefusesThemElsewhere() {
        Path root = new GitFixture("data-files-commented")
            .write("tsconfig.json", COMMENTED)
            .write("web/tsconfig.build.json", COMMENTED)
            .write("web/jsconfig.json", COMMENTED)
            .write(".devcontainer/devcontainer.json", COMMENTED)
            .write(".vscode/settings.json", COMMENTED)
            .write("config/editor.jsonc", COMMENTED)
            .write("package.json", COMMENTED)
            .write("config/tsconfig-notes/settings.json", COMMENTED)
            .root();
        List<String> offences = offences(root, JSON, List.of());
        assertEquals(
            List.of("config/tsconfig-notes/settings.json:2", "package.json:2"),
            offences.stream().map(offence -> offence.substring(0, offence.indexOf(": "))).sorted().toList(),
            offences::toString
        );
    }

    @Test
    void namesARepeatedKeyInACommentedFile() {
        Path root = new GitFixture("data-files-commented-repeated")
            .write("tsconfig.json", "{\n  // options\n  \"include\": [],\n  \"include\": [\"src\"],\n}\n")
            .root();
        assertEquals(
            List.of("tsconfig.json:4: duplicate key \"include\", first given at line 3"),
            offences(root, JSON, List.of())
        );
    }

    @Test
    void leavesGeneratedFilesFixtureCopiesAndUndecodableFilesUnread() {
        byte[] latin = "{\"name\": \"Grüße\", \"name\": 1}\n".getBytes(StandardCharsets.ISO_8859_1);
        Path root = new GitFixture("data-files-unread")
            .write("pnpm-lock.yaml", REPEATED_YAML)
            .write("starter/package.json.fixture", REPEATED_JSON)
            .write("starter/compose.yaml.fixture", REPEATED_YAML)
            .write("legacy.json", latin)
            .write("valid.yml", "name: Build\n")
            .root();
        DataFileCheck check = new DataFileCheck(root, List.of("pnpm-lock.yaml"));
        assertTrue(Verdicts.clean(check.findings()), check.findings()::toString);
        assertEquals(2, check.scanned(), "the valid YAML file and the JSON file left to the encoding check");
        assertEquals(1, check.generated());
    }

    @Test
    void leavesTheTemplatesOfAHelmChartUnread() {
        String template = """
            apiVersion: v1
            kind: ConfigMap
            metadata:
              name: {{ include "app.fullname" . }}
            {{- with .Values.labels }}
              labels: {{- toYaml . | nindent 4 }}
            {{- end }}
            """;
        Path root = new GitFixture("data-files-chart")
            .write("deploy/chart/Chart.yaml", "apiVersion: v2\nname: app\nversion: 0.1.0\n")
            .write("deploy/chart/templates/configmap.yaml", template)
            .write("deploy/chart/templates/jobs/migrate.yaml", template)
            .write("deploy/plain/templates/configmap.yaml", REPEATED_YAML)
            .root();
        assertEquals(
            List.of("deploy/plain/templates/configmap.yaml:2: duplicate key \"name\", first given at line 1"),
            offences(root, YAML, List.of())
        );
        assertEquals(2, new DataFileCheck(root, List.of()).scanned(), "the chart and the template of no chart");
    }

    @Test
    void passesValidFilesAndReportsBothVerdictsClean() {
        Path root = new GitFixture("data-files-valid")
            .write("package.json", "{\"name\": \"app\", \"private\": true}\n")
            .write("application.yaml", "spring:\n  application:\n    name: app\n---\nspring:\n  config: {}\n")
            .write("README.md", "# Readme\n")
            .root();
        DataFileCheck check = new DataFileCheck(root, List.of());
        assertEquals(2, check.findings().size());
        assertTrue(Verdicts.clean(check.findings()), check.findings()::toString);
        assertEquals(2, check.scanned());
    }

    @Test
    void marksTheCommentedFilesByNameSuffixAndDirectory() {
        assertTrue(DataFileCheck.commented(Path.of("tsconfig.json")));
        assertTrue(DataFileCheck.commented(Path.of("a/tsconfig.app.json")));
        assertTrue(DataFileCheck.commented(Path.of("a/tsconfig-base.json")));
        assertTrue(DataFileCheck.commented(Path.of("a/jsconfig.json")));
        assertTrue(DataFileCheck.commented(Path.of(".devcontainer/devcontainer.json")));
        assertTrue(DataFileCheck.commented(Path.of(".devcontainer.json")));
        assertTrue(DataFileCheck.commented(Path.of(".vscode/extensions.json")));
        assertTrue(DataFileCheck.commented(Path.of("a/b.JSONC")));
        assertFalse(DataFileCheck.commented(Path.of("package.json")));
        assertFalse(DataFileCheck.commented(Path.of(".claude/settings.json")));
        assertFalse(DataFileCheck.commented(Path.of("vscode/settings.json")));
        assertFalse(DataFileCheck.commented(Path.of("mytsconfig.json")));
    }
}

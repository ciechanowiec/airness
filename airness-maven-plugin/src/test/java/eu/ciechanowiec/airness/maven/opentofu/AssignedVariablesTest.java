package eu.ciechanowiec.airness.maven.opentofu;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AssignedVariablesTest {

    @Test
    @SneakyThrows
    void readsTheVariablesOfTheFilesOpentofuReadsByItselfAndNothingInsideTheirValues(@TempDir Path root) {
        Path child = Files.createDirectory(root.resolve("child"));
        List<Path> files = List.of(
            Files.writeString(
                root.resolve("terraform.tfvars"), "postgres = \"17\"\n# valkey = \"8\"\nhosts = {\n  site = \"a\"\n}\n"
            ),
            Files.writeString(
                root.resolve("prod.auto.tfvars.json"), "{\"mysql\": \"8.4\", \"tags\": {\"team\": \"a\"}}\n"
            ),
            Files.writeString(root.resolve("stage.tfvars"), "mariadb = \"11.8\"\n"),
            Files.writeString(child.resolve("terraform.tfvars"), "redis = \"7\"\n")
        );
        assertEquals(Set.of("postgres", "hosts", "mysql", "tags"), AssignedVariables.of(root, files));
    }
}

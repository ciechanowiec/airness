package eu.ciechanowiec.airness.governance.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A file is OpenTofu configuration by the suffix OpenTofu reads a module by, in both of its syntaxes.
 */
class OpentofuFilesTest {

    @Test
    void readsBothSyntaxesOfAConfigurationAndNothingBesideThem() {
        assertEquals(
            List.of("infra/main.tf", "infra/main.tf.json"),
            Stream.of(
                "infra/main.tf", "infra/main.tf.json", "infra/main.tofu", "infra/prod.tfvars", "infra/a.tftest.hcl",
                "infra/.terraform.lock.hcl", "infra.tf/README.md", "/"
            ).filter(file -> OpentofuFiles.configuration(Path.of(file))).toList()
        );
    }

    @Test
    void readsTheLockFileByItsWholeName() {
        assertEquals(
            List.of("infra/.terraform.lock.hcl"),
            Stream.of("infra/.terraform.lock.hcl", "infra/terraform.lock.hcl", "infra/main.tf", "/")
                .filter(file -> OpentofuFiles.lock(Path.of(file))).toList()
        );
    }
}

package eu.ciechanowiec.airness.maven.opentofu;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Both syntaxes of OpenTofu read into the same blocks, whatever a text or a comment inside them says.
 */
class BlockTest {

    private final Path directory;

    BlockTest(@TempDir Path directory) {
        this.directory = directory;
    }

    @Test
    void readsBlocksLabelsAndLines() {
        Block file = this.read(
            "main.tf", """
                variable "size" {
                  type = number

                  validation {
                    condition     = var.size > 0
                    error_message = "Not positive."
                  }
                }

                resource terraform_data "value" { input = var.size }
                """
        );
        Block variable = file.blocks().getFirst();
        Block resource = file.blocks().getLast();
        assertAll(
            () -> assertEquals(List.of("size"), variable.labels()),
            () -> assertEquals(4, variable.all("validation").findFirst().orElseThrow().line()),
            () -> assertEquals(List.of("terraform_data", "value"), resource.labels()),
            () -> assertEquals("var.size", resource.literal("input"))
        );
    }

    @Test
    void readsNoBlockOutOfATextAHeredocOrAComment() {
        Block file = this.read(
            "main.tf", """
                # check "commented" {
                // check "slashed" {
                /* check "starred" {
                */
                locals {
                  quoted  = "a \\" } check \\"no\\" { $${ ${join("}", ["{", "${var.deep}"])} %%{"
                  heredoc = <<-EOT
                    }
                    check "heredoc" {
                    EOT
                  after = 1
                }
                check "real" {}
                """
        );
        assertAll(
            () -> assertEquals(List.of("locals", "check"), file.blocks().stream().map(Block::type).toList()),
            () -> assertEquals("1", file.blocks().getFirst().literal("after")),
            () -> assertEquals(List.of("real"), file.blocks().getLast().labels())
        );
    }

    @Test
    void readsTheReferencesOfAListOverLinesCommentsAndInstances() {
        String written = """
            run "refused" {
              expect_failures = [
                var.size, # var.other
                terraform_data.value["a.b]"],
                data.external.answer[0],
                resource.terraform_data.named,
                terraform_data.legacy.0,
                terraform_data.part[0].input,
                ephemeral.random_password.secret,
                output.size,
                check.healthy,
              ]
            }
            """;
        assertEquals(
            List.of(
                "var.size", "terraform_data.value", "data.external.answer", "terraform_data.named",
                "terraform_data.legacy", "terraform_data.part", "ephemeral.random_password.secret", "output.size",
                "check.healthy"
            ),
            this.read("some.tftest.hcl", written).blocks().getFirst().references("expect_failures")
        );
    }

    @Test
    void readsTheJsonSyntaxIntoTheSameBlocks() {
        Block file = this.read(
            "some.tftest.json", """
                {
                  "variables": {"size": 2},
                  "run": {
                    "refused": {
                      "command": "plan",
                      "module": {"source": "./size"},
                      "assert": [{"condition": "${output.size == 2}"}, {"condition": "${output.size > 1}"}],
                      "expect_failures": ["var.size", "terraform_data.value[0]"]
                    }
                  }
                }
                """
        );
        Block run = file.all("run").findFirst().orElseThrow();
        assertAll(
            () -> assertEquals(List.of("refused"), run.labels()),
            () -> assertEquals("plan", run.literal("command")),
            () -> assertEquals("./size", run.all("module").findFirst().orElseThrow().literal("source")),
            () -> assertEquals(2, run.all("assert").count()),
            () -> assertEquals(List.of("var.size", "terraform_data.value"), run.references("expect_failures")),
            () -> assertEquals(
                List.of("size"), file.all("variables").findFirst().orElseThrow().names().toList()
            )
        );
    }

    @Test
    void readsWhatItCanOfATextOpenTofuRefuses() {
        assertAll(
            () -> assertTrue(this.read("open.tf", "check \"open\" {\n  a = \"${").holds("check")),
            () -> assertTrue(this.read("escaped.tf", "check \"open\" {}\nlocals {\n  a = \"\\").holds("check")),
            () -> assertTrue(this.read("heredoc.tf", "check \"open\" {}\nlocals {\n  a = <<E\n").holds("check")),
            () -> assertTrue(this.read("label.tf", "check \"open\"\n").holds("check")),
            () -> assertEquals(List.of(), this.read("broken.tf.json", "{\"check\"").blocks())
        );
    }

    @SneakyThrows
    private Block read(String name, String text) {
        return Block.read(Files.writeString(this.directory.resolve(name), text));
    }
}

package eu.ciechanowiec.airness.maven.npm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TracedPackagesTest {

    private static final String STORE = "node_modules/.pnpm/";

    @TempDir
    private Path output;

    @Test
    void namesAPackageOnlyADevelopmentDependencyBringsWhoseCodeTheTraceKept() {
        this.ships("left-pad", "1.3.0", "left-pad@1.3.0/node_modules/left-pad", "index.js", "test/all.js");
        this.ships("@scope/assert", "2.0.0", "@scope+assert@2.0.0/node_modules/@scope/assert", "lib/index.js");
        this.ships("tape", "5.0.0", "tape@5.0.0/node_modules/tape");
        this.ships("@acme/ui", "1.0.0", "ui/node_modules/@acme/ui", "index.js");
        Findings found = TracedPackages.in(
            List.of(this.output, this.output.resolve("absent")), List.of(
                resolved("left-pad", "1.3.0", true), resolved("@scope/assert", "2.0.0", false),
                resolved("tape", "5.0.0", false)
            )
        );
        assertEquals(
            List.of(this.output + " ships @scope/assert@2.0.0, which only a development dependency brings"),
            found.offences(),
            "a noticed package, one with its manifest alone and a member of the workspace are none"
        );
        assertTrue(found.toString().contains("outputFileTracingExcludes"), found::toString);
    }

    @SneakyThrows
    private void ships(String name, String version, String place, String... files) {
        Path directory = Files.createDirectories(this.output.resolve(STORE + place));
        Files.writeString(
            directory.resolve("package.json"), "{\"name\": \"%s\", \"version\": \"%s\"}".formatted(name, version)
        );
        for (String file : files) {
            Files.createDirectories(directory.resolve(file).getParent());
            Files.writeString(directory.resolve(file), "module.exports = 1");
        }
    }

    private static NpmPackage resolved(String name, String version, boolean production) {
        return new NpmPackage(
            name, version, "MIT", new ShippedPackage.Edges(false, List.of()), true, production, Map.of()
        );
    }
}

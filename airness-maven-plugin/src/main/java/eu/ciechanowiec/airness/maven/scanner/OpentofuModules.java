package eu.ciechanowiec.airness.maven.scanner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Runs OpenTofu in each module of one scan: every module is initialized from its committed lock file, a root module is
 * validated, and a module that holds tests is tested.
 *
 * <p>A module another one calls is validated through its caller, so on its own it is only tested. The tests of a
 * module that is not valid are left out, because they would only repeat what makes it invalid.
 *
 * @param run    runs one OpenTofu command in a module
 * @param roots  the root modules, relative to the repository root
 * @param tested the modules that hold tests, relative to the repository root
 */
record OpentofuModules(OpentofuRun run, List<Path> roots, List<Path> tested) {

    /**
     * Copies both lists, so the scan cannot change while it runs.
     *
     * @param run    runs one OpenTofu command in a module
     * @param roots  the root modules
     * @param tested the modules that hold tests
     */
    OpentofuModules {
        roots = List.copyOf(roots);
        tested = List.copyOf(tested);
    }

    /**
     * Checks every module.
     *
     * @return one finding per defect, in the order of the modules
     * @throws IOException when a command fails without saying why
     */
    List<String> findings() throws IOException {
        List<String> findings = new ArrayList<>();
        for (Path module : Stream.concat(this.roots.stream(), this.tested.stream()).distinct().sorted().toList()) {
            findings.addAll(this.findings(module));
        }
        return List.copyOf(findings);
    }

    private List<String> findings(Path module) throws IOException {
        List<String> invalid = this.invalid(module);
        return invalid.isEmpty() && this.tested.contains(module) ? this.failing(module) : invalid;
    }

    private List<String> invalid(Path module) throws IOException {
        Path initialized = this.run.output(module, "init.txt");
        int exit = this.run.execute("init", module, initialized);
        if (exit != 0) {
            return errors(module, initialized);
        }
        return this.roots.contains(module) ? this.diagnostics(module) : List.of();
    }

    private List<String> diagnostics(Path module) throws IOException {
        Path report = this.run.output(module, "validate.json");
        int exit = this.run.execute("validate", module, report);
        return OpentofuReport.diagnostics(module, exit, report);
    }

    private List<String> failing(Path module) throws IOException {
        Path report = this.run.output(module, "test.json");
        int exit = this.run.execute("test", module, report);
        return OpentofuTestReport.read(report).findings(module, exit);
    }

    private static List<String> errors(Path module, Path initialized) throws IOException {
        Path log = initialized.resolveSibling(initialized.getFileName() + ".log");
        List<String> errors = OpentofuReport.errors(
            module, Files.readString(initialized) + System.lineSeparator() + Files.readString(log)
        );
        if (errors.isEmpty()) {
            throw new IOException("tofu init failed in " + module + " without naming an error; see " + initialized);
        }
        return errors;
    }
}

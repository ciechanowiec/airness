package eu.ciechanowiec.airness.maven.scanner;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Runs one OpenTofu command after another in the modules of a scan, and keeps what each printed.
 *
 * @param directory where the output of every command goes
 * @param commands  the command that runs an operation in a module
 * @param execution executes a command with its standard output in a file, and its standard error beside it
 */
record OpentofuRun(Path directory, BiFunction<String, Path, List<String>> commands, Execution execution) {

    /**
     * Where the output of one command goes.
     *
     * @param module the module, relative to the repository root
     * @param name   what to call the output of the command
     * @return the file
     */
    Path output(Path module, String name) {
        String place = module.toString().isEmpty() ? "root" : module.toString().replace('/', '-');
        return this.directory.resolve(place + '-' + name);
    }

    /**
     * Runs an operation in a module.
     *
     * @param operation the operation, such as {@code validate}
     * @param module    the module, relative to the repository root
     * @param output    where its standard output goes
     * @return the exit code
     * @throws IOException when the command cannot run
     */
    int execute(String operation, Path module, Path output) throws IOException {
        return this.execution.execute(this.commands.apply(operation, module), output);
    }

    /**
     * Executes a command on the host.
     */
    @FunctionalInterface
    interface Execution {

        /**
         * Executes the command.
         *
         * @param command the command
         * @param output  where its standard output goes
         * @return the exit code
         * @throws IOException when the command cannot run
         */
        int execute(List<String> command, Path output) throws IOException;
    }
}

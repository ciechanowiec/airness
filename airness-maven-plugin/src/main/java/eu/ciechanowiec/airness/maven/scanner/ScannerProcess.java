package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.container.DigestPin;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Executes a pinned scanner with isolated configuration and bounded process lifetime.
 * The host captures tool output, so the container needs no writable bind mount.
 *
 * @param image immutable scanner image
 * @param tree  invocation inputs and output
 */
public record ScannerProcess(String image, ScannerTree tree) {

    /**
     * The start of every scanner container's command: removed when it ends, with an init process to reap what
     * the tool leaves behind, no capability and no privilege escalation.
     */
    public static final List<String> HARDENED_RUN = List.of(
        "docker", "run", "--rm", "--init", "--cap-drop=ALL", "--security-opt=no-new-privileges"
    );

    List<String> command(String executable, List<String> arguments) {
        this.validate(executable);
        List<String> command = new ArrayList<>(HARDENED_RUN);
        command.addAll(
            List.of(
                "--mount", "type=bind,source=" + this.tree.input() + ",target=" + MountProbe.INPUT + ",readonly",
                "--mount", "type=bind,source=" + this.tree.directory() + ",target=/output,readonly",
                "--workdir", MountProbe.INPUT, "--entrypoint", executable
            )
        );
        command.addAll(List.of("--network", "none"));
        command.add(this.image);
        command.addAll(arguments);
        return List.copyOf(command);
    }

    /**
     * The command that runs the scanner over its standard input, with no mount at all.
     *
     * <p>For a scanner that reads one file at a time and whose image carries no shell to probe a mount
     * with. The container still has no network, no capability and no way to gain privileges.
     *
     * @param executable the scanner entry point
     * @param arguments  the scanner arguments
     * @return the command
     */
    List<String> standardInputCommand(String executable, List<String> arguments) {
        this.validate(executable);
        List<String> command = new ArrayList<>(HARDENED_RUN);
        command.addAll(List.of("--interactive", "--network", "none", "--entrypoint", executable, this.image));
        command.addAll(arguments);
        return List.copyOf(command);
    }

    List<String> probeCommand() {
        return this.command(
            "/bin/sh", List.of(
                "-c",
                "set -eu; test -f " + MountProbe.INPUT + "/.airness-scanner-input; find " + MountProbe.INPUT
                    + " -type f -exec cat {} + > /dev/null"
            )
        );
    }

    void validate(String executable) {
        if (!DigestPin.pins(this.image)) {
            throw new IllegalArgumentException("Scanner image must have a version and immutable digest: " + this.image);
        }
        String tool = "python".equals(executable) ? "checkov" : executable;
        boolean probe = "/bin/sh".equals(executable);
        List<String> allowed = probe
            ? Stream.of("shellcheck", "checkov", "actionlint", "zizmor", OpentofuCommands.EXECUTABLE)
                .map(ScannerTools::image).toList()
            : List.of(ScannerTools.image(tool));
        if (!allowed.contains(this.image)) {
            throw new IllegalArgumentException("The " + tool + " image is owned by the installed Airness policy");
        }
    }
}

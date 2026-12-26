package eu.ciechanowiec.airness.maven.scanner;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The OpenTofu commands Airness runs, each in the pinned image.
 *
 * <p>Formatting is checked like any other scan, offline over the read-only input. A root module is initialized and
 * then validated over the writable copy of the input the scan staged, because initialization writes the module's
 * {@code .terraform} directory. Initialization is the one scanner step that reaches the network: it downloads the
 * providers and modules the committed lock file pins and refuses any other, into a provider cache kept between
 * runs. It carries no credentials and configures no backend. Validation, the printing of the configuration and the
 * tests then run with no network, so a test proves what the configuration decides and reaches no provider's service.
 * All of them run as the
 * owner of the staged copy, so what they write can be deleted with it.
 */
@UtilityClass
final class OpentofuCommands {

    static final String EXECUTABLE = "tofu";
    static final String SHOW = "show";
    private static final String PROVIDERS = "/providers";
    private static final String ROOTS = "/opt/hostca";
    private static final String NO_COLOR = "-no-color";

    static List<String> format() {
        return List.of("fmt", "-check", "-recursive", "-list=true", NO_COLOR);
    }

    /**
     * The command that runs one operation in a module.
     *
     * @param process   the pinned OpenTofu over the staged repository
     * @param workspace what its commands mount beside the staged repository
     * @param operation {@code init}, {@code validate}, {@code show} or {@code test}
     * @param module    the module, relative to the repository root
     * @return the command
     */
    static List<String> of(ScannerProcess process, OpentofuWorkspace workspace, String operation, Path module) {
        return "init".equals(operation) ? init(process, workspace, module)
            : offline(process, workspace, module, operation);
    }

    private static List<String> init(ScannerProcess process, OpentofuWorkspace workspace, Path module) {
        List<String> command = start(process, workspace, module);
        command.addAll(
            List.of(
                "--mount", "type=bind,source=" + workspace.providers() + ",target=" + PROVIDERS,
                "--mount", "type=bind,source=" + workspace.roots() + ",target=" + ROOTS + ",readonly",
                "--env", "SSL_CERT_DIR=" + ROOTS, process.image(),
                "init", "-backend=false", "-lockfile=readonly", "-input=false", NO_COLOR
            )
        );
        return List.copyOf(command);
    }

    private static List<String> offline(
        ScannerProcess process, OpentofuWorkspace workspace, Path module, String operation
    ) {
        List<String> command = start(process, workspace, module);
        command.addAll(
            List.of(
                "--network", "none",
                "--mount", "type=bind,source=" + workspace.providers() + ",target=" + PROVIDERS + ",readonly",
                process.image(), operation, "-json", NO_COLOR
            )
        );
        // Without a target, show prints the state. The configuration is what a root module names without one.
        Stream.of("-config").filter(_ -> SHOW.equals(operation)).forEach(command::add);
        return List.copyOf(command);
    }

    private static List<String> start(ScannerProcess process, OpentofuWorkspace workspace, Path module) {
        process.validate(EXECUTABLE);
        String directory = module.toString().isEmpty() ? MountProbe.INPUT : MountProbe.INPUT + '/' + module;
        List<String> command = new ArrayList<>(ScannerProcess.HARDENED_RUN);
        command.addAll(
            List.of(
                "--mount", "type=bind,source=" + process.tree().input() + ",target=" + MountProbe.INPUT,
                "--workdir", directory, "--entrypoint", EXECUTABLE,
                "--env", "HOME=/tmp", "--env", "TF_IN_AUTOMATION=1", "--env", "TF_PLUGIN_CACHE_DIR=" + PROVIDERS
            )
        );
        workspace.owner().ifPresent(owner -> command.addAll(List.of("--user", owner)));
        return command;
    }
}

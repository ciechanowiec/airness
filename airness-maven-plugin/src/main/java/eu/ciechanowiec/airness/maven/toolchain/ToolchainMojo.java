package eu.ciechanowiec.airness.maven.toolchain;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.maven.AbstractPreflightMojo;
import eu.ciechanowiec.airness.maven.OncePerSession;
import eu.ciechanowiec.airness.maven.report.ReportProjects;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.apache.maven.Maven;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * The build runs the toolchain {@code .airness/toolchain.properties} pins, each tool by exact release, and in CI
 * inside the dev container.
 *
 * <p>The JDK and {@link Maven} a build runs on decide what it compiles and which plugins resolve, so a build on other
 * releases verifies a different project than the one the harness was proven with. This runs first, at
 * {@link LifecyclePhase#VALIDATE validate}, once per build, and even when tests are skipped, because an artifact
 * built and installed by the wrong JDK is wrong whether or not its tests ran. See {@link ToolchainCheck} for
 * what is held to the manifest.
 */
@Mojo(name = "toolchain", defaultPhase = LifecyclePhase.VALIDATE, threadSafe = true)
@Justification(
    "A preflight goal whose only tie outside its package is the preflight base, which the lifecycle, report and"
        + " repository goals extend as well. The base stays in the root package and this goal stays with the"
        + " toolchain it checks."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
public final class ToolchainMojo extends AbstractPreflightMojo {

    private static final Duration ANSWER = Duration.ofSeconds(30);

    @Override
    protected List<String> requiredProblems() {
        boolean first = OncePerSession.firstRun(this.session().getRepositorySession().getData(), this.getClass());
        return first ? this.check().problems() : List.of();
    }

    @Override
    protected List<String> problems() {
        return List.of();
    }

    @Override
    protected String summary(int count) {
        return "The toolchain check refused the build (" + count + " problem(s), each printed above with its repair)";
    }

    private ToolchainCheck check() {
        String maven = Objects.requireNonNull(
            Maven.class.getPackage().getImplementationVersion(),
            "Maven core carries no implementation version in its manifest"
        );
        return new ToolchainCheck(
            ToolchainManifest.shipped(),
            Machine.of(System.getenv(), Machine.MARKER, ReportProjects.extended(this.project())),
            MachineProbe.running(command -> CommandOutput.of(command, ANSWER), maven)
        );
    }
}

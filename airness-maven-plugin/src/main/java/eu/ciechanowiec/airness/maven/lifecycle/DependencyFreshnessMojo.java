package eu.ciechanowiec.airness.maven.lifecycle;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.container.ContainerFreshnessCheck;
import eu.ciechanowiec.airness.governance.dependency.DependencyFreshnessCheck;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.OncePerSession;
import eu.ciechanowiec.airness.maven.node.project.NpmRegistries;
import eu.ciechanowiec.airness.maven.npm.NodeToolchain;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.npm.NpmFreshness;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * No declared dependency, plugin, or parent trails the latest stable release by two major versions or
 * more, and every Airness-owned container image is checked for available stable tags and digest drift.
 *
 * <p>This runs once over every pom in the reactor and its complete parent chain. Reading raw poms
 * reaches management, reporting, plugin classpaths, annotation processors, and inactive profiles
 * instead of limiting the verdict to coordinates active in the effective model. It reports every
 * stable update, fails only Maven coordinates at the major-version bound, and reports container updates
 * without a failure threshold. It fails rather than passes when a registry cannot be read.
 *
 * <p>In a build that declares a node project, the Node and pnpm the harness pins answer to the same bound,
 * read from the Node release index and the npm registry. The npm packages themselves are judged per module by
 * {@code npm-dependencies}, once each module has written its inventory.
 */
@Mojo(name = "dependency-freshness", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class DependencyFreshnessMojo extends AbstractGovernanceMojo {

    private static final String NODE_RELEASES = "https://nodejs.org/dist/index.json";

    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/";

    @Override
    protected List<Findings> findings() {
        DependencyFreshnessCheck dependencies = new DependencyFreshnessCheck(
            VersionCoordinates.from(this.session()), MAVEN_CENTRAL
        );
        this.getLog().info(
            "Version checking asked Maven Central about " + dependencies.scanned() + " coordinate(s)"
        );
        this.reportUpdates(dependencies);
        ContainerFreshnessCheck containers = new ContainerFreshnessCheck(
            VersionImages.from(this.session())
        );
        this.reportContainers(containers);
        return Stream.concat(dependencies.findings().stream(), this.toolchain().stream()).toList();
    }

    // The Node and pnpm the harness pins, in a build that declares a node project and so installs them.
    private List<Findings> toolchain() {
        boolean node = this.session().getProjects().stream().anyMatch(project -> !NpmEvidence.of(project).isEmpty());
        if (!node) {
            return List.of();
        }
        NpmFreshness check = NodeToolchain.pinned().freshness(
            NODE_RELEASES, NpmRegistries.of(this.repositoryRoot(), System.getenv())
        );
        this.getLog().info("Version checking asked the Node release index and the npm registry about the toolchain");
        if (check.updates().isEmpty()) {
            this.getLog().info("The pinned Node and pnpm are current");
        } else {
            this.getLog().info("The following stable toolchain updates are available:");
            check.updates().forEach(update -> this.getLog().info("  " + update.report()));
        }
        return check.findings();
    }

    @Override
    protected boolean applies() {
        return OncePerSession.firstRun(
            this.session().getRepositorySession().getData(), this.getClass()
        );
    }

    private void reportUpdates(DependencyFreshnessCheck check) {
        if (check.updates().isEmpty()) {
            this.getLog().info("Every checked dependency, plugin, and parent is current");
        } else {
            this.getLog().info("The following stable version updates are available:");
            check.updates().forEach(update -> this.getLog().info("  " + update.report()));
        }
        if (!check.refusedLatest().isEmpty()) {
            this.getLog().info(
                "The following newest releases are refused by name, so the freshness bound stops short:"
            );
            check.refusedLatest().forEach(note -> this.getLog().info("  " + note));
        }
    }

    private void reportContainers(ContainerFreshnessCheck check) {
        this.getLog().info(
            "Version checking asked Docker Hub about " + check.scanned() + " container image(s)"
        );
        if (check.updates().isEmpty()) {
            this.getLog().info("Every checked container image tag is current");
        } else {
            this.getLog().info("The following stable container image updates are available:");
            check.updates().forEach(update -> this.getLog().info("  " + update));
        }
        if (!check.drifts().isEmpty()) {
            this.getLog().info("The following pinned container tags now resolve to different digests:");
            check.drifts().forEach(drift -> this.getLog().info("  " + drift));
        }
    }
}

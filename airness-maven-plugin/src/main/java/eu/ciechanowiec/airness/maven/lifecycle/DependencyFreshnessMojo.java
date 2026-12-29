package eu.ciechanowiec.airness.maven.lifecycle;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.Refusal;
import eu.ciechanowiec.airness.governance.blocklist.Blocklist;
import eu.ciechanowiec.airness.governance.container.ContainerFreshnessCheck;
import eu.ciechanowiec.airness.governance.container.ImageRegistries;
import eu.ciechanowiec.airness.governance.container.ProjectImageFreshness;
import eu.ciechanowiec.airness.governance.dependency.DependencyFreshnessCheck;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.OncePerSession;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.scanner.NucleiTemplates;
import eu.ciechanowiec.airness.maven.toolchain.ReleaseSources;
import eu.ciechanowiec.airness.maven.toolchain.ToolchainFreshness;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import eu.ciechanowiec.airness.maven.version.ProjectImages;
import eu.ciechanowiec.airness.maven.version.ReactorNodeProjects;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * No declared dependency, plugin, or parent trails the latest stable release by two major versions or
 * more, and every container image, the ones Airness owns and the ones the repository names, is checked for
 * available stable tags and digest drift.
 *
 * <p>This runs once over every pom in the reactor and its complete parent chain. Reading raw poms
 * reaches management, reporting, plugin classpaths, annotation processors, and inactive profiles
 * instead of limiting the verdict to coordinates active in the effective model. It reports every
 * stable update, fails only Maven coordinates at the major-version bound, and reports container
 * updates without a failure threshold. It fails rather than passes when a registry cannot be read and
 * gave no answer lately. The one exception is a registry that answers and refuses an anonymous reader
 * an image the repository names, as a private registry does: that image is listed as unread, because a
 * refusal is an answer about the image rather than a failure to get one, and a project's private
 * registry is no reason for its build to fail.
 *
 * <p>The images the repository names are read with the readers the blocklist judges them with: Dockerfiles,
 * compose files, workflows, shell scripts and Azure Pipelines definitions, the Testcontainers references of every
 * module's Java sources, and the services wrapper of every node project a module declares. One set of
 * registries serves both reports, so a catalogue is read once however many files and reports ask about it.
 *
 * <p>The last answer of every publisher is kept, as {@link PublisherAnswers} describes, and stands in with a warning
 * while the publisher cannot be read. The builds of one day ask Maven Central about each artifact once.
 *
 * <p>The npm packages of a node project are judged per module by {@code npm-dependencies}, once each module has
 * written its inventory.
 *
 * <p>The build of Airness itself also holds the toolchain {@code .airness/toolchain.properties} pins to the
 * releases each tool's publisher lists, Temurin, Node and Ubuntu Base by their long-term-support releases alone. No
 * other repository can move those pins, so none is held to them. See {@link ToolchainFreshness} for the bound. The
 * same build reports a newer release of the templates the {@code image} gate scans with, without a threshold.
 */
@Mojo(name = "dependency-freshness", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class DependencyFreshnessMojo extends AbstractGovernanceMojo {

    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/";

    private static final String INDENT = "  ";

    @Override
    protected List<Findings> findings() {
        PublisherAnswers answers = PublisherAnswers.inHome();
        DependencyFreshnessCheck dependencies = new DependencyFreshnessCheck(
            VersionCoordinates.from(this.session()), MAVEN_CENTRAL, answers
        );
        this.getLog().info(
            "Version checking asked Maven Central about " + dependencies.scanned() + " coordinate(s)"
        );
        this.getLog().info(
            "%d of those answers were kept from earlier today in %s".formatted(
                answers.keptAnswers(), answers.directory()
            )
        );
        this.reportUpdates(dependencies);
        ImageRegistries registries = new ImageRegistries(answers);
        ContainerFreshnessCheck containers = new ContainerFreshnessCheck(
            VersionImages.from(this.session()), registries
        );
        this.reportContainers(containers);
        ProjectImageFreshness images = new ProjectImageFreshness(
            ProjectImages.from(
                this.repositoryRoot(), this.reactorSourceRoots(), ReactorNodeProjects.of(this.session().getProjects())
            ), registries,
            reference -> Blocklist.image(reference).map(Refusal::reason)
        );
        this.reportProjectImages(images);
        List<Findings> toolchain = RepositoryProjects.selfTree(this.project(), this.repositoryRoot())
            ? this.ownPins(ReleaseSources.published(answers)) : List.of();
        answers.standIns().forEach(this.getLog()::warn);
        return Stream.of(dependencies.findings(), toolchain).flatMap(List::stream).toList();
    }

    // What Airness alone pins, and so alone can move.
    private List<Findings> ownPins(ReleaseSources sources) {
        this.reportTemplates(sources);
        return this.pinnedToolchain(sources);
    }

    private void reportTemplates(ReleaseSources sources) {
        NucleiTemplates templates = NucleiTemplates.pinned();
        this.getLog().info("Version checking asked GitHub about the releases of the Nuclei templates");
        templates.update(sources.releases(NucleiTemplates.NAME, templates.release())).ifPresentOrElse(
            update -> {
                this.getLog().info("The following newer release of the Nuclei templates is available:");
                this.getLog().info(INDENT + update);
            },
            () -> this.getLog().info("The pinned release of the Nuclei templates is current")
        );
    }

    // The toolchain the manifest pins, against the releases each tool's publisher lists.
    private List<Findings> pinnedToolchain(ReleaseSources sources) {
        ToolchainFreshness check = ToolchainFreshness.of(ToolchainManifest.shipped(), sources::releases);
        this.getLog().info("Version checking asked the publishers of the pinned toolchain about its releases");
        if (check.updates().isEmpty()) {
            this.getLog().info("Every tool of the pinned toolchain is current");
        } else {
            this.getLog().info("The following stable releases of the pinned toolchain are newer than its pins:");
            check.updates().forEach(update -> this.getLog().info(INDENT + update));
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
            check.updates().forEach(update -> this.getLog().info(INDENT + update.report()));
        }
        if (!check.refusedLatest().isEmpty()) {
            this.getLog().info(
                "The following newest releases are refused by name, so the freshness bound stops short:"
            );
            check.refusedLatest().forEach(note -> this.getLog().info(INDENT + note));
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
            check.updates().forEach(update -> this.getLog().info(INDENT + update));
        }
        if (!check.drifts().isEmpty()) {
            this.getLog().info("The following pinned container tags now resolve to different digests:");
            check.drifts().forEach(drift -> this.getLog().info(INDENT + drift));
        }
    }

    private void reportProjectImages(ProjectImageFreshness check) {
        this.getLog().info(
            "Version checking asked image registries about " + check.scanned() + " project container image(s)"
        );
        if (check.current()) {
            this.getLog().info("Every checked project container image tag is current");
        }
        Stream.of(ProjectImageFreshness.Section.values())
            .filter(section -> !check.lines(section).isEmpty())
            .forEach(section -> this.reportSection(section.heading(), check.lines(section)));
    }

    private void reportSection(String heading, List<String> lines) {
        this.getLog().info(heading);
        lines.forEach(line -> this.getLog().info(INDENT + line));
    }
}

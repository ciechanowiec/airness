package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.content.TypographyScanCheck;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.Scope;
import eu.ciechanowiec.airness.maven.asset.RepositorySettings;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.ProjectBuilder;
import org.jspecify.annotations.Nullable;

/**
 * Every committable file uses plain ASCII typography: the hyphen rather than a dash, three periods
 * rather than an ellipsis character, and straight quotation marks. A file a generator owns, as the stack
 * layers, the {@code airness.generated.files} property or a node project's {@code airness.generatedArtefacts}
 * declare it, carries its generator's text and is left unread, since an edit there would not outlive the generator.
 */
@Mojo(name = "typography", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class TypographyMojo extends AbstractRepositoryMojo {

    private static final String EXCLUDES = "airness.typography.excludes";
    private static final List<String> SELF_FIXTURES = List.of(
        "airness-it/typography-fixture.txt"
    );

    /**
     * Repository-relative path prefixes to leave unread, comma-separated. A prefix is matched one whole
     * path segment at a time, so {@code src} leaves {@code src-generated} in the scan.
     *
     * <p>This defaults to nothing on purpose. A default naming the vendored directories a project
     * usually has would fail in a project that has none of them, since a prefix excluding nothing is
     * itself reported, and a harness whose first build fails on its own default teaches a consumer to
     * reach for the switch rather than the list.
     */
    @Parameter(property = EXCLUDES)
    private @Nullable String excludes;

    /**
     * Repository-relative paths of further files a generator owns, comma-separated, which the scan leaves unread
     * beside the files the stack layers and the node projects declare generated.
     */
    @Parameter(property = RepositorySettings.GENERATED)
    private @Nullable String generated;

    private final ProjectBuilder builder;

    /**
     * Receives the builder that reads the models of every module in the repository.
     *
     * @param builder the Maven project builder
     */
    @Inject
    public TypographyMojo(ProjectBuilder builder) {
        this.builder = builder;
    }

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        RepositorySettings settings = RepositorySettings.of(
            this.builder, this.session().getProjectBuildingRequest(), this.project(), root
        );
        List<String> owned = settings.generatedFiles(this.generated);
        List<String> exclusions = this.exclusions(settings);
        TypographyScanCheck check = new TypographyScanCheck(root, exclusions, owned);
        this.getLog().info("Typography left " + check.generated() + " generated file(s) unread");
        check.skipped().forEach(
            (prefix, count) -> this.getLog().info(
                "Typography exemption " + prefix + " left " + count + " file(s) unread"
            )
        );
        this.getLog().info("Typography read " + check.scanned() + " tracked file(s)");
        Scope.requireRead(check.scanned(), "files", exclusions);
        return check.findings();
    }

    private List<String> exclusions(RepositorySettings settings) {
        Stream<String> configured = settings.entries(EXCLUDES, this.excludes).stream();
        Stream<String> fixtures = RepositoryProjects.selfTree(this.project(), this.repositoryRoot())
            ? SELF_FIXTURES.stream() : Stream.empty();
        return Stream.concat(configured, fixtures).distinct().toList();
    }
}

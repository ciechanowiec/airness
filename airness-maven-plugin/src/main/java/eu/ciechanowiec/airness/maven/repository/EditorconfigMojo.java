package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.indentation.EditorconfigCheck;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.CommaList;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.Scope;
import eu.ciechanowiec.airness.maven.asset.GeneratedDenialMojo;
import eu.ciechanowiec.airness.maven.asset.RepositorySites;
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
 * Every committable text file keeps the line endings, the final newline, the trailing whitespace and the charset
 * the {@code .editorconfig} it answers to declares, and an XML file its indentation as well. A file a generator
 * owns, as the stack layers, the {@code airness.generated.files} property or a node project's
 * {@code airness.generatedArtefacts} declare it, is left unread, and so is a path {@link FileRoles} exempts by role.
 *
 * <p>The files are the ones git lists as committable, never found by walking the tree, so a directory git ignores
 * is never entered: a dependency directory a package manager links into itself costs nothing, however deep the
 * links go.
 */
@Mojo(name = "editorconfig", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class EditorconfigMojo extends AbstractRepositoryMojo {

    // The types a CMS generates for Airness's own starter, which the starter's generated-file gate compares byte
    // for byte with what the CMS writes, so they keep its formatting. The starter is a fixture rather than a
    // project, so no node project declares them generated.
    private static final List<String> SELF_GENERATED = List.of(
        "airness-starters/payload-cms/src/payload-types.ts"
    );

    /**
     * Repository-relative paths of further files a generator owns, comma-separated, which the check leaves unread
     * beside the files the stack layers and the node projects declare generated.
     */
    @Parameter(property = "airness.generated.files")
    private @Nullable String generated;

    private final ProjectBuilder builder;

    /**
     * Receives the builder that reads the models of every module in the repository.
     *
     * @param builder the Maven project builder
     */
    @Inject
    public EditorconfigMojo(ProjectBuilder builder) {
        this.builder = builder;
    }

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        List<String> owned = GeneratedDenialMojo.generated(
            root, RepositorySites.read(this.builder, this.session().getProjectBuildingRequest(), root),
            CommaList.entries(this.generated)
        );
        Stream<String> self = RepositoryProjects.selfTree(this.project(), root)
            ? SELF_GENERATED.stream() : Stream.empty();
        List<String> unread = Stream.concat(owned.stream(), self).toList();
        FileRoles roles = FileRoles.linted();
        EditorconfigCheck check = new EditorconfigCheck(root, unread, roles::exempts);
        this.getLog().info("Editorconfig left " + check.generated() + " generated file(s) unread");
        this.getLog().info("Editorconfig exempts " + roles.patterns().size() + " role pattern(s)");
        this.getLog().info("Editorconfig read " + check.scanned() + " committable file(s)");
        Scope.requireRead(check.scanned(), "files", roles.patterns());
        return check.findings();
    }
}

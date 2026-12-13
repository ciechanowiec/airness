package eu.ciechanowiec.airness.maven.toolchain;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * Moves every tool the toolchain manifest pins to the newest release of its pinned line, rewriting its release,
 * addresses and checksums.
 *
 * <p>The manifest belongs to Airness, and a governed project receives it through {@code assets-sync}, so this
 * runs in the Airness repository alone, where it rewrites the managed asset. Every checksum is computed over the
 * archive this goal downloads, which for Docker Engine, whose releases publish none, is the only checksum there
 * is, so the change is reviewed as any other before it is committed. See {@link ToolchainRefresh} for which
 * release a tool moves to.
 */
@Mojo(name = "toolchain-refresh", aggregator = true, threadSafe = true)
@Justification(
    "A maintenance goal whose only tie outside its package is the repository facts it asks whether it runs in"
        + " Airness. It stays with the toolchain it rewrites."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
public final class ToolchainRefreshMojo extends AbstractMojo {

    private static final String ASSET
        = "airness-assets/src/main/resources/airness/files/generic/.airness/toolchain.properties.asset";

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        MavenProject top = Objects.requireNonNull(this.session, "Maven did not inject the session")
            .getTopLevelProject();
        if (!RepositoryProjects.selfRepository(top)) {
            throw new MojoFailureException(
                "The toolchain manifest belongs to Airness, and a governed project receives it through assets-sync;"
                    + " refresh it in the Airness repository"
            );
        }
        Path asset = Repository.rootFrom(top.getBasedir().toPath()).resolve(ASSET);
        try {
            RefreshedManifest refreshed = new ToolchainRefresh(
                ReleaseSources.published()::releases, PlaywrightBrowser::named, ArchiveDigest::sha256
            ).refreshed(Files.readString(asset));
            Files.writeString(asset, refreshed.manifest());
            this.report(refreshed);
        } catch (IOException exception) {
            throw new MojoExecutionException("Could not rewrite " + asset, exception);
        } catch (IllegalStateException exception) {
            throw new MojoExecutionException("Could not refresh the toolchain: " + exception.getMessage(), exception);
        }
    }

    private void report(RefreshedManifest refreshed) {
        if (refreshed.moves().isEmpty()) {
            this.getLog().info("Every pinned tool is the newest release of its line");
        } else {
            refreshed.moves().forEach(move -> this.getLog().info("Moved " + move));
            this.getLog().info(
                "Tag the dev container image in the devcontainer.json asset with the digest"
                    + " SelfDevelopmentContainerImageTest names, then install airness-assets and write the"
                    + " repository's copies with assets-sync"
            );
        }
    }
}

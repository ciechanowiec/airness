package eu.ciechanowiec.airness.maven.toolchain;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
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
 * addresses and checksums, and moves the dev container's Dockerfile to today's snapshot of the Ubuntu archive,
 * rewriting the version of every package it pins from the snapshot.
 *
 * <p>The manifest belongs to Airness, and a governed project receives it through {@code assets-sync}, so this
 * runs in the Airness repository alone, where it rewrites the managed asset. Every checksum is computed over the
 * archive this goal downloads, which for Docker Engine, whose releases publish none, is the only checksum there
 * is, so the change is reviewed as any other before it is committed. See {@link ToolchainRefresh} for which
 * release a tool moves to.
 */
@Mojo(name = "toolchain-refresh", aggregator = true, threadSafe = true)
public final class ToolchainRefreshMojo extends AbstractMojo {

    private static final String ASSET
        = "airness-assets/src/main/resources/airness/files/generic/.airness/toolchain.properties.asset";
    private static final String DOCKERFILE
        = "airness-assets/src/main/resources/airness/files/generic/.devcontainer/Dockerfile.asset";
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("yyyyMMdd'T'000000'Z'", Locale.ROOT);
    private static final Duration TIMEOUT = Duration.ofMinutes(2);
    private static final int OK = 200;
    // The suites and components the dev container's Dockerfile reads from the snapshot.
    private static final List<String> SUITES = List.of("resolute", "resolute-updates", "resolute-security");
    private static final List<String> COMPONENTS = List.of("main", "universe");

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
        Path root = Repository.rootFrom(top.getBasedir().toPath());
        Path asset = root.resolve(ASSET);
        Path dockerfile = root.resolve(DOCKERFILE);
        PublisherAnswers answers = PublisherAnswers.inHome();
        try {
            RefreshedManifest refreshed = new ToolchainRefresh(
                ReleaseSources.published(answers)::releases, PlaywrightBrowser::named, ArchiveDigest::sha256
            ).refreshed(Files.readString(asset));
            answers.standIns().forEach(this.getLog()::warn);
            SnapshotPins pins = new SnapshotPins(Files.readString(dockerfile));
            String moment = MOMENT.format(LocalDate.now(ZoneOffset.UTC));
            RefreshedManifest snapshot = pins.moved(moment, newest(moment, pins.packages()));
            Files.writeString(asset, refreshed.manifest());
            Files.writeString(dockerfile, snapshot.manifest());
            this.report(Stream.concat(refreshed.moves().stream(), snapshot.moves().stream()).toList());
        } catch (IOException exception) {
            throw new MojoExecutionException("Could not rewrite " + asset + " or " + dockerfile, exception);
        } catch (IllegalStateException | UncheckedIOException exception) {
            throw new MojoExecutionException("Could not refresh the toolchain: " + exception.getMessage(), exception);
        }
    }

    private void report(List<String> moves) {
        if (moves.isEmpty()) {
            this.getLog().info("Every pinned tool and package is the newest release of its line");
        } else {
            moves.forEach(move -> this.getLog().info("Moved " + move));
            this.getLog().info(
                "Tag the dev container image in the devcontainer.json asset with the digest"
                    + " SelfDevelopmentContainerImageTest names, name an OpenTofu that moved in the opentofu.image"
                    + " property of the root pom as well, install airness-assets, write the repository's"
                    + " copies with assets-sync, and list the image's packages with devcontainer-inventory"
            );
        }
    }

    // The highest version of each package across the snapshot's indexes of every suite and component, read for the
    // processor of a GitHub runner, as Ubuntu publishes one version of a package for every processor.
    private static Map<String, String> newest(String moment, Set<String> packages) {
        Map<String, String> newest = new HashMap<>();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            SUITES.stream().flatMap(
                suite -> COMPONENTS.stream().map(
                    component -> URI.create(
                        SnapshotPins.SERVICE + moment + "/dists/" + suite + '/' + component
                            + "/binary-amd64/Packages.gz"
                    )
                )
            ).forEach(address -> read(client, address, packages, newest));
        }
        return newest;
    }

    private static void read(HttpClient client, URI address, Set<String> packages, Map<String, String> newest) {
        HttpRequest request = HttpRequest.newBuilder(address).timeout(TIMEOUT).GET().build();
        try {
            read(address, client.send(request, HttpResponse.BodyHandlers.ofInputStream()), packages, newest);
        } catch (IOException exception) {
            throw new UncheckedIOException(address + " could not be read", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading " + address, exception);
        }
    }

    private static void read(
        URI address, HttpResponse<InputStream> response, Set<String> packages, Map<String, String> newest
    ) throws IOException {
        try (InputStream body = response.body()) {
            if (response.statusCode() != OK) {
                throw new IllegalStateException(address + " answered with HTTP " + response.statusCode());
            }
            SnapshotPins.read(new GZIPInputStream(body), packages, newest);
        }
    }
}

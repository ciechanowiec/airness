package eu.ciechanowiec.airness.governance.action;

import java.time.Instant;
import java.util.Optional;

/**
 * Where the releases of an action and their dates are read from.
 *
 * <p>The check never reaches a network itself, so each test hands it the releases it judges, and the build hands it
 * {@link GitHubReleases}.
 */
public interface ActionReleaseSource {

    /**
     * The releases of the repository that holds an action.
     *
     * @param slug the repository, as {@code owner/repo}
     * @return its releases, or nothing when an anonymous reader is shown no such repository
     * @throws IllegalStateException when the releases could not be read, which fails the build
     */
    Optional<ActionReleases> releases(String slug);

    /**
     * When a release came out.
     *
     * @param slug    the repository, as {@code owner/repo}
     * @param release one of its releases
     * @return the date
     * @throws IllegalStateException when the date could not be read, which fails the build
     */
    Instant date(String slug, ActionRelease release);
}

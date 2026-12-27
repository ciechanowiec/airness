package eu.ciechanowiec.airness.governance.action;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Every stable release of one repository that holds actions, from the oldest version to the newest.
 *
 * <p>A tag its publisher moves from release to release, such as {@code v6} beside {@code v6.1.0}, is left out: it
 * names no release, so neither a comment nor a freshness verdict can rest on it. A repository that releases under
 * single numbers alone, such as {@code v16}, keeps them, since no longer tag repeats them.
 *
 * @param listed the releases
 */
public record ActionReleases(List<ActionRelease> listed) {

    /**
     * Copies the releases, so the answer cannot change after it was read.
     *
     * @param listed the releases
     */
    public ActionReleases {
        listed = List.copyOf(listed);
    }

    /**
     * Reads the releases out of the tags of a repository.
     *
     * @param tags the commit each tag points to, by the name of the tag
     * @return the releases
     */
    static ActionReleases of(Map<String, String> tags) {
        List<ActionRelease> versions = tags.entrySet().stream()
            .flatMap(tag -> ActionRelease.of(tag.getKey(), tag.getValue()).stream())
            .sorted(ActionRelease.ORDER)
            .toList();
        return new ActionReleases(
            versions.stream().filter(version -> versions.stream().noneMatch(version::aliasOf)).toList()
        );
    }

    /**
     * The release a tag names.
     *
     * @param tag the tag, as a comment writes it
     * @return the release, empty when no release has that tag
     */
    Optional<ActionRelease> named(String tag) {
        return this.listed.stream().filter(release -> release.tag().equals(tag)).findFirst();
    }

    /**
     * The newest release made of a commit, of the given series before any other, because a repository that releases
     * several products may tag one commit for each of them.
     *
     * @param commit the full commit
     * @param series the series to look in first
     * @return the release, empty when none was made of that commit
     */
    Optional<ActionRelease> at(String commit, String series) {
        return Stream.concat(this.series(series).stream(), this.listed.reversed().stream())
            .filter(release -> release.commit().equals(commit))
            .findFirst();
    }

    /**
     * Every later version of a release's own series, the newest first.
     *
     * @param release the release
     * @return the later versions
     */
    List<ActionRelease> after(ActionRelease release) {
        return this.series(release.series()).stream()
            .filter(other -> !other.version().equals(release.version()))
            .takeWhile(other -> ActionRelease.ORDER.compare(other, release) > 0)
            .toList();
    }

    /**
     * Every release of a series, the newest first.
     *
     * @param series the series, empty for the one without a name
     * @return the releases
     */
    List<ActionRelease> series(String series) {
        return this.listed.reversed().stream().filter(release -> release.series().equals(series)).toList();
    }
}

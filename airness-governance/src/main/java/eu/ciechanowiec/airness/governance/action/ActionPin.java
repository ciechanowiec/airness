package eu.ciechanowiec.airness.governance.action;

import eu.ciechanowiec.airness.governance.Refusal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * One action as a workflow pins it, judged against the releases of the repository that holds it.
 *
 * @param action   the action and the ref it is pinned to
 * @param comment  the first word of the comment beside it, empty without a comment
 * @param releases the releases of its repository, none when it cannot be judged by them
 * @param source   where the date of a release is read from
 * @param bound    how long a newer release may be out before the pin fails
 */
record ActionPin(
    ActionReference action, String comment, ActionReleases releases, ActionReleaseSource source, ActionBound bound
) {

    /**
     * Why the pin does not state which release it is.
     *
     * @return the refusal, empty when the pin is the commit of the release its comment names
     */
    Optional<Refusal> unstated() {
        if (!this.action.immutable()) {
            return this.refused(
                this.action.toString(), "a tag or a branch, which can be moved to another commit at any time"
            );
        }
        return this.judgeable() ? this.misnamed() : Optional.empty();
    }

    private Optional<Refusal> misnamed() {
        return this.releases.named(this.comment).map(this::remade).orElseGet(
            () -> this.refused(
                this.written(), this.comment.isEmpty() ? "no comment names its release"
                    : "its comment names no stable release of " + this.action.slug()
            )
        );
    }

    // The release the comment names, when it was made of another commit than the pinned one. An attacker who moves
    // the tags of an action makes a correct pin look wrong, so no commit but the pinned one is ever named here.
    private Optional<Refusal> remade(ActionRelease release) {
        return Optional.of(release.commit()).filter(commit -> !commit.equals(this.action.revision())).map(
            commit -> new Refusal(
                this.written(), release.tag() + " is the commit " + commit,
                this.releases.at(this.action.revision(), release.series()).map(this::pinned).orElse(
                    "the pinned commit until a person has compared the two, because the publisher may have moved"
                        + " the tag"
                )
            )
        );
    }

    /**
     * Why the pin is too old.
     *
     * @return the refusal, empty when no newer release has been out longer than allowed, or when the pin does not
     *         state which release it is
     */
    Optional<Refusal> overdue() {
        return this.newer().stream()
            .filter(release -> this.bound.passed(this.released(release)))
            .findFirst()
            .map(
                release -> new Refusal(
                    this.written(),
                    "%s has been out since %s, more than %d days".formatted(
                        release.tag(), date(this.released(release)), this.bound.days()
                    ),
                    this.settled(this.newer()).map(this::pinned).orElseThrow()
                )
            );
    }

    /**
     * The newer release the pin can move to, and the last day it may stay.
     *
     * @return the line, empty when the pin is the newest release
     */
    Optional<String> update() {
        List<ActionRelease> newer = this.newer();
        return this.settled(newer).map(
            latest -> "%s %s -> %s, fails after %s".formatted(
                this.action.slug(), this.comment, this.pinned(latest),
                date(
                    this.bound.deadline(
                        newer.stream().map(this::released).min(Instant::compareTo).orElseThrow()
                    )
                )
            )
        );
    }

    /**
     * Whether the repository of the action lists any release the pin can be held to.
     *
     * @return whether it does
     */
    boolean judgeable() {
        return !this.releases.listed().isEmpty();
    }

    private List<ActionRelease> newer() {
        return this.releases.named(this.comment)
            .filter(release -> release.commit().equals(this.action.revision()))
            .map(this.releases::after)
            .orElseGet(List::of);
    }

    // The release the pin already is, or else the newest one of the series the ref or the comment belongs to.
    private Optional<Refusal> refused(String subject, String reason) {
        String series = this.releases.named(this.action.revision()).or(() -> this.releases.named(this.comment))
            .map(ActionRelease::series)
            .orElse("");
        String replacement = this.releases.at(this.action.revision(), series)
            .or(() -> this.settled(this.releases.series(series)))
            .map(this::pinned)
            .orElseGet(
                () -> this.judgeable() ? "the full commit of a release of " + this.action.slug()
                    + ", with its tag in a comment beside it" : "the full commit it points to"
            );
        return Optional.of(new Refusal(subject, reason, replacement));
    }

    private Optional<ActionRelease> settled(List<ActionRelease> candidates) {
        return candidates.stream().filter(release -> this.bound.settled(this.released(release))).findFirst();
    }

    private Instant released(ActionRelease release) {
        return this.source.date(this.action.slug(), release);
    }

    private String written() {
        return this.comment.isEmpty() ? this.action.toString() : this.action + " # " + this.comment;
    }

    private String pinned(ActionRelease release) {
        return new ActionReference(
            this.action.owner(), this.action.repository(), this.action.path(), release.commit()
        ) + " # " + release.tag();
    }

    private static LocalDate date(Instant instant) {
        return LocalDate.ofInstant(instant, ZoneOffset.UTC);
    }
}

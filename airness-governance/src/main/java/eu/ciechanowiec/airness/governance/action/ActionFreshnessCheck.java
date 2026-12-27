package eu.ciechanowiec.airness.governance.action;

import eu.ciechanowiec.airness.governance.BlocklistFiles;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Refusal;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.YamlText;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Every action the repository's CI uses is pinned to the commit of the release its comment names, and no newer
 * release has been out for more than {@value #DAYS} days.
 *
 * <p>The bound is a time and not a number of major versions, because actions number their releases too unevenly for
 * that: one publishes three major versions in a year, and another fixes everything under one major version for years.
 * A pin that moved to the newest release has at least the whole bound before it can fail again.
 *
 * <p>The files and the {@code uses} values are the ones {@link ActionRuntimeCheck} reads. A value that names no
 * action is left to that check. Releases are compared by version and not by date, because a publisher still
 * repairs an old major version after a new one is out. {@link ActionRelease} says which tags are releases.
 *
 * <p>An action that cannot be judged is reported and does not fail: one in a repository GitHub shows no anonymous
 * reader, and one whose repository tags no version. The second has no release to move to, and a repository that is
 * private is no reason for the build to fail. Either is still pinned to a full commit.
 */
public final class ActionFreshnessCheck {

    /**
     * How many days a newer release may be out before a pin fails.
     */
    static final int DAYS = 30;

    /**
     * The same bound for Airness itself, shorter so the workflows it hands to new projects start with time left.
     */
    static final int SELF_DAYS = 14;

    // A workflow a starter carries, or an asset whose file name spells the path it is written to.
    private static final Pattern SHIPPED = Pattern.compile(
        "(?:.*/)?\\.github(?:/|%2F)workflows(?:/|%2F)[^/]+\\.ya?ml(?:\\.asset)?"
    );
    private static final Pattern BLANK = Pattern.compile("\\s+");
    private static final String UNSTATED = "Actions a CI file uses that are not pinned to the commit of a release"
        + " named in a comment beside them";

    private final ActionReleaseSource source;
    private final ActionBound bound;
    private final int scanned;
    private final List<Judged> judged;

    /**
     * Reads the actions of the given files once and judges each.
     *
     * @param root   the working tree root
     * @param files  the CI files
     * @param source where the releases of an action are read from
     * @param bound  how long a newer release may be out
     */
    ActionFreshnessCheck(Path root, Collection<Path> files, ActionReleaseSource source, ActionBound bound) {
        this.source = source;
        this.bound = bound;
        this.scanned = files.size();
        this.judged = files.stream().flatMap(file -> this.pins(root, file)).toList();
    }

    /**
     * Judges the workflows and composite actions of a governed repository.
     *
     * @param root   the working tree root
     * @param source where the releases of an action are read from
     * @return the check
     */
    public static ActionFreshnessCheck governed(Path root, ActionReleaseSource source) {
        return new ActionFreshnessCheck(
            root, BlocklistFiles.workflows(root, Repository.trackedFiles(root)), source,
            new ActionBound(Instant.now(), DAYS)
        );
    }

    /**
     * Judges the workflows and composite actions of Airness itself, with the workflows it hands to projects, by the
     * shorter bound.
     *
     * @param root   the working tree root
     * @param source where the releases of an action are read from
     * @return the check
     */
    public static ActionFreshnessCheck self(Path root, ActionReleaseSource source) {
        return new ActionFreshnessCheck(root, selfFiles(root), source, new ActionBound(Instant.now(), SELF_DAYS));
    }

    /**
     * The CI files of Airness itself and the workflows it hands to projects.
     *
     * @param root the working tree root
     * @return the files
     */
    static List<Path> selfFiles(Path root) {
        List<Path> tracked = Repository.trackedFiles(root);
        return Stream.concat(
            BlocklistFiles.workflows(root, tracked).stream(),
            tracked.stream().filter(file -> SHIPPED.matcher(root.relativize(file).toString()).matches())
        ).distinct().toList();
    }

    /**
     * How many CI files the check read, which a caller logs so the reach of a clean verdict is on the record.
     *
     * @return the number of files read
     */
    public int scanned() {
        return this.scanned;
    }

    /**
     * Every action that does not state its release, then every action a newer release has replaced for too long.
     *
     * @return the two verdicts this check produces
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(UNSTATED, this.refusals(ActionPin::unstated).toList()),
            new Findings(
                "Actions a CI file uses that a newer release has replaced for more than " + this.bound.days() + " days",
                this.refusals(ActionPin::overdue).toList()
            )
        );
    }

    /**
     * Every newer release a pin can move to before the bound fails it, one line for each action and pin.
     *
     * @return the lines
     */
    public List<String> updates() {
        return this.judged.stream()
            .map(Judged::pin)
            .filter(pin -> pin.overdue().isEmpty())
            .flatMap(pin -> pin.update().stream())
            .distinct()
            .toList();
    }

    /**
     * Every repository whose actions cannot be judged, with the reason.
     *
     * @return the lines
     */
    public List<String> unjudged() {
        return this.judged.stream()
            .map(Judged::pin)
            .filter(pin -> !pin.judgeable())
            .map(pin -> pin.action().slug())
            .distinct()
            .map(
                slug -> slug + (this.source.releases(slug).isPresent() ? " tags no version"
                    : " is shown to no anonymous reader")
            ).toList();
    }

    private Stream<String> refusals(Function<ActionPin, Optional<Refusal>> rule) {
        return this.judged.stream().flatMap(
            one -> rule.apply(one.pin()).map(refusal -> refusal.at(one.location())).stream()
        );
    }

    private Stream<Judged> pins(Path root, Path file) {
        String text = Repository.readText(file).orElse("");
        List<String> lines = WorkflowFile.lines(text);
        return WorkflowFile.actions(text).stream().flatMap(
            written -> this.pin(written.value(), lines.get(written.line() - 1))
                .map(pin -> new Judged(root.relativize(file) + ":" + written.line(), pin))
        );
    }

    private Stream<ActionPin> pin(String written, String line) {
        return ActionUses.read(written) instanceof ActionReference action ? Stream.of(
            new ActionPin(
                action, BLANK.split(YamlText.comment(line), 2)[0],
                this.source.releases(action.slug()).orElseGet(() -> new ActionReleases(List.of())), this.source,
                this.bound
            )
        ) : Stream.empty();
    }

    /**
     * One pin with the place it is written at.
     *
     * @param location the file and the line
     * @param pin      the pin
     */
    private record Judged(String location, ActionPin pin) {
    }
}

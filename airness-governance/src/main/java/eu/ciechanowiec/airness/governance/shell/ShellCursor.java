package eu.ciechanowiec.airness.governance.shell;

import java.util.Arrays;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A place in a shell script, which moves forward over what a pattern reads there.
 */
final class ShellCursor {

    private static final Pattern LINE_BREAK = Pattern.compile("\\n");

    private final Matcher matcher;
    private final int length;
    private final int first;
    private final int[] breaks;

    /**
     * A cursor at the start of a script.
     *
     * @param script the script
     * @param first  the one-based line the script starts on
     */
    ShellCursor(String script, int first) {
        this.matcher = LINE_BREAK.matcher(script);
        this.length = script.length();
        this.first = first;
        this.breaks = LINE_BREAK.matcher(script).results().mapToInt(MatchResult::start).toArray();
    }

    /**
     * Whether the script goes on.
     *
     * @return whether anything is left to read
     */
    boolean more() {
        return this.matcher.regionStart() < this.length;
    }

    /**
     * Whether a pattern reads something here, which leaves the cursor where it is.
     *
     * @param pattern the pattern
     * @return whether it matches here
     */
    boolean at(Pattern pattern) {
        return this.matcher.usePattern(pattern).lookingAt();
    }

    /**
     * Moves over what a pattern reads here.
     *
     * @param pattern the pattern
     * @return what it read, empty when it does not match here
     */
    Optional<MatchResult> read(Pattern pattern) {
        Optional<MatchResult> found = Optional.of(this.matcher).filter(_ -> this.at(pattern))
            .map(Matcher::toMatchResult);
        found.ifPresent(result -> this.matcher.region(result.end(), this.length));
        return found;
    }

    /**
     * Moves over what a pattern reads here, for a caller that needs none of it.
     *
     * @param pattern the pattern
     * @return whether it matched here
     */
    boolean skips(Pattern pattern) {
        return this.read(pattern).isPresent();
    }

    /**
     * The line of the script the cursor stands on.
     *
     * @return the one-based line
     */
    int line() {
        int place = Arrays.binarySearch(this.breaks, this.matcher.regionStart());
        return this.first + (place < 0 ? -place - 1 : place);
    }
}

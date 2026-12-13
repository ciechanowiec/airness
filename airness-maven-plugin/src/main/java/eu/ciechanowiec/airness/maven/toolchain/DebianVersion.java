package eu.ciechanowiec.airness.maven.toolchain;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Orders the versions of Debian packages the way dpkg and apt order them.
 *
 * <p>A version is {@code [epoch:]upstream[-revision]}. The epoch is compared as a number first, then the upstream
 * version and then the revision, each as alternating runs: a run without digits compared character by character,
 * where a tilde sorts before everything, the end of the run next, a letter by its code and any other character after
 * every letter, and then a run of digits compared as a number.
 */
final class DebianVersion implements Comparator<String> {

    /**
     * The one ordering.
     */
    static final DebianVersion ORDER = new DebianVersion();

    private static final int AFTER_LETTERS = 256;
    private static final char TILDE = '~';
    private static final Pattern RUNS = Pattern.compile("(\\D*)(\\d*)");

    private DebianVersion() {
    }

    @Override
    public int compare(String first, String second) {
        int epochs = Long.compare(epoch(first), epoch(second));
        if (epochs != 0) {
            return epochs;
        }
        int upstreams = parts(upstream(first), upstream(second));
        return upstreams == 0 ? parts(revision(first), revision(second)) : upstreams;
    }

    private static long epoch(String version) {
        int colon = version.indexOf(':');
        return colon < 0 ? 0 : Long.parseLong(version.substring(0, colon));
    }

    private static String upstream(String version) {
        String unepoched = version.substring(version.indexOf(':') + 1);
        int dash = unepoched.lastIndexOf('-');
        return dash < 0 ? unepoched : unepoched.substring(0, dash);
    }

    private static String revision(String version) {
        String unepoched = version.substring(version.indexOf(':') + 1);
        int dash = unepoched.lastIndexOf('-');
        return dash < 0 ? "" : unepoched.substring(dash + 1);
    }

    // dpkg's verrevcmp: the runs of both versions in turn, a missing run reading as an empty one.
    private static int parts(String first, String second) {
        List<Run> left = runs(first);
        List<Run> right = runs(second);
        return IntStream.range(0, Math.max(left.size(), right.size()))
            .map(index -> run(left, index).compareTo(run(right, index))).filter(order -> order != 0).findFirst()
            .orElse(0);
    }

    private static List<Run> runs(String part) {
        return RUNS.matcher(part).results().filter(match -> !match.group().isEmpty())
            .map(match -> new Run(match.group(1), match.group(2))).toList();
    }

    private static Run run(List<Run> runs, int index) {
        return index < runs.size() ? runs.get(index) : new Run("", "");
    }

    /**
     * A run without digits and the run of digits after it.
     *
     * @param letters the run without digits, possibly empty
     * @param digits  the run of digits, possibly empty, which reads as zero
     */
    private record Run(String letters, String digits) implements Comparable<Run> {

        @Override
        public int compareTo(Run other) {
            int order = IntStream.range(0, Math.max(this.letters.length(), other.letters.length()))
                .map(index -> weight(this.letters, index) - weight(other.letters, index))
                .filter(difference -> difference != 0).findFirst().orElse(0);
            return order == 0 ? number(this.digits).compareTo(number(other.digits)) : order;
        }

        // The weight of a character of a run without digits, where the end of the run weighs nothing.
        private static int weight(String letters, int index) {
            if (index >= letters.length()) {
                return 0;
            }
            return weight(letters.charAt(index));
        }

        private static int weight(char character) {
            if (character == TILDE) {
                return -1;
            }
            return Character.isLetter(character) ? character : character + AFTER_LETTERS;
        }

        private static BigInteger number(String digits) {
            return digits.isEmpty() ? BigInteger.ZERO : new BigInteger(digits);
        }
    }
}

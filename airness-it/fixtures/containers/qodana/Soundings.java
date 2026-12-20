package org.sample;

import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A run of soundings, holding six values of its own beside the bounds and tables it reads them
 * against, every one of which is written out because no literal may stand in the body.
 */
public final class Soundings {

    private static final Duration SHORTEST = Duration.ofSeconds(15);

    private static final Duration LONGEST = Duration.ofMinutes(30);

    private static final Pattern LABEL = Pattern.compile("[A-J]([1-9]|10)");

    private static final List<String> LETTERS = List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J");

    private static final List<Integer> DEPTHS = List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9);

    private final String vessel;

    private final String station;

    private final String label;

    private final int depth;

    private final long taken;

    private final boolean confirmed;

    /**
     * Records one run.
     *
     * @param vessel    who took the soundings
     * @param station   where they were taken
     * @param label     which cell of the grid they name
     * @param depth     how deep the water was
     * @param taken     how long the run lasted, in seconds
     * @param confirmed whether a second run agreed
     */
    public Soundings(String vessel, String station, String label, int depth, long taken, boolean confirmed) {
        this.vessel = vessel;
        this.station = station;
        this.label = label;
        this.depth = depth;
        this.taken = taken;
        this.confirmed = confirmed;
    }

    /**
     * Answers whether this run is worth keeping, which is a labelled cell, a depth the table holds
     * and a duration inside the two bounds.
     *
     * @return whether it is worth keeping
     */
    public boolean sound() {
        Duration lasted = Duration.ofSeconds(this.taken);
        return this.confirmed
            && LABEL.matcher(this.label).matches()
            && LETTERS.contains(this.label.substring(0, 1))
            && DEPTHS.contains(this.depth)
            && !lasted.minus(SHORTEST).isNegative()
            && !lasted.minus(LONGEST).isPositive();
    }

    /**
     * Answers where the run was taken.
     *
     * @return the vessel and the station it worked from
     */
    public String where() {
        return this.vessel + " at " + this.station;
    }
}

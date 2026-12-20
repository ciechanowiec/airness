package org.sample;

/**
 * A budget counted in whole units, whose figures sit inside the allowlist the harness wrote down.
 */
public final class Budget {

    private final long allowance;

    /**
     * Sets the budget.
     *
     * @param allowance how much the budget allows
     */
    public Budget(long allowance) {
        this.allowance = allowance;
    }

    /**
     * Answers the allowance cut to the three units a run may spend at once.
     *
     * @return the allowance, or three where the allowance is larger
     */
    public long spendable() {
        return this.allowance > 3L ? 3L : this.allowance;
    }
}

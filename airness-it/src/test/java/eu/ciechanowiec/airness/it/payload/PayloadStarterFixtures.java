package eu.ciechanowiec.airness.it.payload;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.StarterApplication;
import lombok.experimental.UtilityClass;

/**
 * The application {@code airness:new} makes from the payload-cms starter, which the payload domain makes and verifies
 * as the starters domain does the others, so that CI runs its Extended build, one of the longest cases, apart from
 * theirs. The application and its verification each run once, when the first case reaches them.
 */
@UtilityClass
final class PayloadStarterFixtures {

    /**
     * The application made from the payload-cms starter, as it was right after the goal.
     *
     * @return the application
     */
    static StarterApplication application() {
        return Made.APPLICATION;
    }

    /**
     * The Extended verification of the application made from the payload-cms starter.
     *
     * @return the finished build
     */
    static Execution verification() {
        return Verified.BUILD;
    }

    /**
     * The application made from the payload-cms starter, once its Extended verification is over.
     *
     * @return the application
     */
    static Consumer verified() {
        return Verified.APPLICATION;
    }

    private static final class Made {

        private static final StarterApplication APPLICATION = StarterApplication.make("payload-cms", "content-site");
    }

    private static final class Verified {

        private static final Execution BUILD = Made.APPLICATION.verify();
        private static final Consumer APPLICATION = Made.APPLICATION.application();
    }
}

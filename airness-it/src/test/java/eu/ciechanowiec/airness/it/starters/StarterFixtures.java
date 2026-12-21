package eu.ciechanowiec.airness.it.starters;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.StarterApplication;
import lombok.experimental.UtilityClass;

/**
 * The application {@code airness:new} makes from the spring-boot starter, under the group the request names, and its
 * Extended verification, each run once, when the first case reaches it.
 */
@UtilityClass
final class StarterFixtures {

    /**
     * The application made from the spring-boot starter, as it was right after the goal.
     *
     * @return the application
     */
    static StarterApplication springBoot() {
        return Made.SPRING_BOOT;
    }

    /**
     * The Extended verification of the application made from the spring-boot starter.
     *
     * @return the finished build
     */
    static Execution springBootVerification() {
        return Verified.SPRING_BOOT;
    }

    /**
     * The application made from the spring-boot starter, once its Extended verification is over.
     *
     * @return the application
     */
    static Consumer springBootVerified() {
        return Verified.APPLICATION;
    }

    private static final class Made {

        private static final StarterApplication SPRING_BOOT = StarterApplication.make("spring-boot", "task-tracker");
    }

    private static final class Verified {

        private static final Execution SPRING_BOOT = Made.SPRING_BOOT.verify();
        private static final Consumer APPLICATION = Made.SPRING_BOOT.application();
    }
}

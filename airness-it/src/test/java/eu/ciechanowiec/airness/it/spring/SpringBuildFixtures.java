package eu.ciechanowiec.airness.it.spring;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.SpringFixtures;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The Spring Boot consumer of the spring cases and its builds, run once and in order: unit tests alone, the same in
 * report-only mode, then a full verification once the context test exists. Every other spring case starts from a
 * copy of the verified application, which carries what that verification left in its build directory.
 */
@UtilityClass
final class SpringBuildFixtures {

    private static final String CLEAN = "clean";

    /**
     * A build of the spring consumer, every build of it run on first use.
     *
     * @param id the build's execution id
     * @return the finished build
     * @throws IllegalArgumentException when no build of the spring consumer has the id
     */
    static Execution execution(String id) {
        return Optional.ofNullable(Run.BY_ID.get(id))
            .orElseThrow(() -> new IllegalArgumentException("the spring consumer has no build " + id));
    }

    /**
     * The spring consumer, once its full verification has run.
     *
     * @return the consumer
     */
    static Consumer verified() {
        return Run.VERIFIED;
    }

    /**
     * A copy of the spring consumer as its full verification left it.
     *
     * @param name the name of the copy's directory, unique within the run
     * @return the copy
     */
    static Consumer copy(String name) {
        return Consumer.empty(name).copyFrom(Run.VERIFIED.directory(), ".");
    }

    private static final class Run {

        private static final Consumer CONSUMER = SpringFixtures.application("spring-app", "spring_assets");
        private static final Execution UNIT_MISSING = CONSUMER.maven("spring_unit_missing", CLEAN, "verify");
        private static final Execution MISSING_REPORT_ONLY = CONSUMER.maven(
            "spring_missing_report_only", CLEAN, "test", "airness:spring-context", "-Dairness.enforce=false"
        );
        private static final Execution VERIFY = SpringFixtures.contextTest(CONSUMER)
            .maven("spring_verify", CLEAN, "verify");
        private static final Consumer VERIFIED = CONSUMER;
        private static final Map<String, Execution> BY_ID = Stream.of(UNIT_MISSING, MISSING_REPORT_ONLY, VERIFY)
            .collect(Collectors.toUnmodifiableMap(Execution::id, Function.identity()));
    }
}

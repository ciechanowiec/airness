package eu.ciechanowiec.airness.it.spring;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.SpringFixtures;
import java.nio.file.Files;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The streaming consumer, the Spring Boot consumer with streaming controllers in place of its plain endpoint, whose
 * timeout policy one case after another rewrites, and every build of it, run once and in that order, so each build
 * sees what the cases before it left. Its last build is the Extended run of the conforming Spring Boot application.
 */
@UtilityClass
final class StreamingFixtures {

    private static final String MAIN = "src/main/java/org/sample/";
    private static final String RESOURCES = "src/main/resources/";
    private static final String PROPERTIES = RESOURCES + "application.properties";
    private static final String PRODUCTION_PROPERTIES = RESOURCES + "application-production.properties";
    private static final String TIMEOUTS = "airness:spring-streaming-timeouts";
    private static final String CLEAN = "clean";
    private static final String TEST = "test";
    private static final String STAGE = "add";
    private static final String EVERYTHING = "--all";
    private static final String CALLBACK = "@CALLBACK@";
    private static final String STREAMS_TEST = "src/test/java/org/sample/StreamsTest.java";
    private static final String VIRTUAL_THREADS = "spring.threads.virtual.enabled=true\n";
    private static final String FINITE_TIMEOUT = "spring.mvc.async.request-timeout=${STREAMING_TIMEOUT:30s}\n";

    private static final String STREAMS = """
        package org.sample;

        import java.io.OutputStream;
        import java.nio.charset.StandardCharsets;
        import lombok.SneakyThrows;
        import org.springframework.http.ResponseEntity;
        import org.springframework.web.bind.annotation.GetMapping;
        import org.springframework.web.bind.annotation.RestController;
        import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

        /**
         * Writes bytes through both return types supported by Spring MVC.
         */
        @RestController
        public final class Streams {

            /**
             * Writes a direct response.
             *
             * @return the response writer
             */
            @GetMapping("/stream/direct")
            public StreamingResponseBody direct() {
                return Streams::write;
            }

            /**
             * Writes a response with an explicit status.
             *
             * @return the wrapped response writer
             */
            @GetMapping("/stream/wrapped")
            public ResponseEntity<StreamingResponseBody> wrapped() {
                return ResponseEntity.ok().body(Streams::write);
            }

            /**
             * Exercises the ordinary failure advice.
             *
             * @return no normal response
             * @throws IllegalArgumentException for the requested failure
             */
            @GetMapping("/stream/failure")
            public String failure() {
                throw new IllegalArgumentException("Requested fixture failure");
            }

            @SneakyThrows
            private static void write(OutputStream output) {
                output.write("streamed".getBytes(StandardCharsets.UTF_8));
            }
        }
        """;

    private static final String STREAMING_SECURITY = """
        package org.sample;

        import lombok.SneakyThrows;
        import org.springframework.context.annotation.Bean;
        import org.springframework.context.annotation.Configuration;
        import org.springframework.security.config.annotation.web.builders.HttpSecurity;
        import org.springframework.security.web.SecurityFilterChain;

        /**
         * Opens only the fixture's named HTTP endpoints.
         */
        @Configuration(proxyBeanMethods = false)
        public final class Security {

            /**
             * Builds the chain used by the real HTTP requests.
             *
             * @param http the chain under construction
             * @return the built chain
             */
            @Bean
            @SneakyThrows
            SecurityFilterChain chain(HttpSecurity http) {
                return http.authorizeHttpRequests(registry -> registry
                    .requestMatchers("/stream/direct", "/stream/wrapped", "/stream/failure", "/error").permitAll()
                    .anyRequest().authenticated()).build();
            }
        }
        """;

    private static final String STREAMING_CONFIGURATION = """
        package org.sample;

        import org.springframework.context.annotation.Configuration;
        import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
        import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

        /**
         * Chooses a timeout for the production MVC dispatcher.
         */
        @Configuration(proxyBeanMethods = false)
        public final class StreamingConfiguration implements WebMvcConfigurer {

            @Override
            public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
                @CALLBACK@
            }
        }
        """;

    /**
     * A build of the streaming consumer, every build of it run on first use.
     *
     * @param id the build's execution id
     * @return the finished build
     * @throws IllegalArgumentException when no build of the streaming consumer has the id
     */
    static Execution execution(String id) {
        return Optional.ofNullable(Run.BY_ID.get(id))
            .orElseThrow(() -> new IllegalArgumentException("the streaming consumer has no build " + id));
    }

    /**
     * The streaming consumer, once every build of it has run.
     *
     * @return the consumer
     */
    static Consumer consumer() {
        return Run.BUILT;
    }

    private static final class Run {

        private static final Consumer CONSUMER = streaming();
        private static final Execution MISSING = CONSUMER.maven("streaming_missing", CLEAN, TEST, TIMEOUTS);
        private static final Execution PROPERTY = CONSUMER
            .write(PROPERTIES, FINITE_TIMEOUT + VIRTUAL_THREADS).maven("streaming_property", CLEAN, TEST, TIMEOUTS);
        private static final Execution STALE = CONSUMER.maven("streaming_stale", TIMEOUTS);
        private static final Execution PROFILE = removed(
            CONSUMER.write(PRODUCTION_PROPERTIES, "spring.mvc.async.request-timeout=0\n")
                .write(PROPERTIES, VIRTUAL_THREADS)
                .maven("streaming_profile", CLEAN, TEST, TIMEOUTS, "-Dspring.profiles.active=production")
        );
        private static final Execution JAVA = CONSUMER.write(
            MAIN + "StreamingConfiguration.java",
            STREAMING_CONFIGURATION.replace(CALLBACK, "configurer.setDefaultTimeout(0).registerCallableInterceptors();")
        ).prepare("streaming_java_format", "process-resources", "-Pformat").git(STAGE, EVERYTHING)
            .maven("streaming_java", CLEAN, TEST, TIMEOUTS);
        // Also the Extended run of the conforming Spring Boot application: one full Extended lifecycle over the base
        // fixture plus a web module proves what a second one over the bare fixture would, for one Qodana run.
        // Commits what the last case staged, without staging anything its build left.
        private static final Execution EXTENDED = CONSUMER.git(
            "commit", "--quiet", "--message", "test(it): exercise streaming timeout governance", "--message",
            "Real HTTP requests exercise direct and wrapped streaming with an explicit production timeout."
        ).maven("streaming_extended", CLEAN, "verify", "-Pextended");
        private static final Consumer BUILT = CONSUMER;
        private static final Map<String, Execution> BY_ID = Stream.of(
            MISSING, PROPERTY, STALE, PROFILE, JAVA, EXTENDED
        ).collect(Collectors.toUnmodifiableMap(Execution::id, Function.identity()));

        // The same application the open-named spring case builds, minus its endpoint: the chain and the advice a web
        // module owes stay, and streaming controllers take its place. The endpoint is staged before it is removed.
        @SneakyThrows
        private static Consumer streaming() {
            Consumer application = SpringFixtures.application("streaming-app", "streaming_assets");
            Consumer streaming = SpringFixtures.webModule(SpringFixtures.contextTest(application), "/api/orders")
                .git(STAGE, EVERYTHING);
            Files.delete(streaming.directory().resolve(MAIN + "Orders.java"));
            streaming.write(MAIN + "Streams.java", STREAMS).write(MAIN + "Security.java", STREAMING_SECURITY)
                .copyFrom(Harness.fixture("spring/streaming/StreamsTest.java"), STREAMS_TEST);
            Files.createDirectories(streaming.directory().resolve(RESOURCES));
            Files.createDirectories(streaming.directory().resolve("src/test/resources"));
            return streaming.prepare("streaming_format", "process-resources", "-Pformat").git(STAGE, EVERYTHING);
        }

        @SneakyThrows
        private static Execution removed(Execution execution) {
            Files.delete(CONSUMER.directory().resolve(PRODUCTION_PROPERTIES));
            return execution;
        }
    }
}

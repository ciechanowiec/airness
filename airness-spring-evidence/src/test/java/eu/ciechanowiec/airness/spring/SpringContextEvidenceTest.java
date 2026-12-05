package eu.ciechanowiec.airness.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.access.intercept.RequestMatcherDelegatingAuthorizationManager;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
@Justification(
    "Spring and the evidence reach these fixtures by reflection, so a private nested fixture leaves its methods"
        + " unused to the compiler, and the package of the tests has no room for them as files of their own."
)
@SuppressWarnings("PackageVisibleInnerClass")
class SpringContextEvidenceTest {

    private static final String DESTINATION = "airness.spring.context.evidence.file";

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void recordsThePrimaryApplicationSourceWhenTheRunIsReady() {
        Path evidence = this.directory.resolve("ready.evidence");

        this.ready(new SpringApplication(ApplicationSource.class), evidence);

        assertEquals(
            List.of(ApplicationSource.class.getName(), runtime(ApplicationSource.class, false, "servlet")),
            Files.readAllLines(evidence),
            "the ready run names its real primary source and how it runs"
        );
    }

    @Test
    @SneakyThrows
    void appendsEveryReadyRunWithoutReplacingEarlierEvidence() {
        Path evidence = this.directory.resolve("several.evidence");

        this.ready(new SpringApplication(SecondSource.class, ApplicationSource.class), evidence);
        this.ready(new SpringApplication(ApplicationSource.class), evidence);

        assertEquals(
            List.of(
                ApplicationSource.class.getName(),
                SecondSource.class.getName(),
                runtime(ApplicationSource.class, false, "servlet"),
                runtime(SecondSource.class, false, "servlet"),
                ApplicationSource.class.getName(),
                runtime(ApplicationSource.class, false, "servlet")
            ),
            Files.readAllLines(evidence),
            "each ready run remains available to the Maven goal"
        );
    }

    @Test
    @SneakyThrows
    void recordsWhatTheReadySecurityChainDecided() {
        Path evidence = this.directory.resolve("open.evidence");

        this.ready(new SpringApplication(ApplicationSource.class), evidence, this.web());

        assertEquals(
            List.of(
                ApplicationSource.class.getName(), runtime(ApplicationSource.class, false, "servlet"),
                "open GET /public", "error-dispatch open"
            ),
            Files.readAllLines(evidence),
            "the run records that it started, what starting it exposed, and where it draws a refusal"
        );
    }

    @Test
    @SneakyThrows
    void recordsVirtualThreadsFromTheEnvironmentTheRunResolved() {
        Path evidence = this.directory.resolve("virtual.evidence");
        this.ready(new SpringApplication(ApplicationSource.class), evidence, virtual());

        assertTrue(
            Files.readAllLines(evidence).contains(runtime(ApplicationSource.class, true, "servlet")),
            "the resolved environment, not a file, says whether the run is on virtual threads"
        );
    }

    @Test
    @SneakyThrows
    void recordsTheWebStackTheApplicationChose() {
        Path evidence = this.directory.resolve("web.evidence");
        SpringApplication reactive = new SpringApplication(ApplicationSource.class);
        reactive.setWebApplicationType(WebApplicationType.REACTIVE);
        SpringApplication unserved = new SpringApplication(SecondSource.class);
        unserved.setWebApplicationType(WebApplicationType.NONE);

        this.ready(reactive, evidence);
        this.ready(unserved, evidence);

        assertTrue(
            Files.readAllLines(evidence).containsAll(
                List.of(runtime(ApplicationSource.class, false, "reactive"), runtime(SecondSource.class, false, "none"))
            ),
            "the stack a property, a test or the classpath decided is recorded"
        );
    }

    @Test
    @SneakyThrows
    void recordsTheAddressesTheReadyApplicationRendersAPageAt() {
        Path evidence = this.directory.resolve("pages.evidence");

        this.ready(new SpringApplication(ApplicationSource.class), evidence, this.pages());

        assertTrue(
            Files.readAllLines(evidence).containsAll(
                List.of("html-route\t/rooms\tPages#room", "html-route\t/rooms/{id}\tPages#room")
            ),
            "the route inventory the browser sweep is reconciled with is written beside the other facts"
        );
    }

    @Test
    void namesNoRootForAnApplicationInTheDefaultPackage() {
        assertEquals(
            Set.of(),
            SpringContextEvidence.roots(List.of("Application")),
            "a source in the default package names no package a handler could sit under"
        );
    }

    @Test
    void namesTheRootOfEachApplicationSourceThatHasOne() {
        assertEquals(
            Set.of("com.example", "com.other"),
            SpringContextEvidence.roots(List.of("com.example.Application", "com.other.Second", "Bare")),
            "each source that declares a package contributes the package it declares"
        );
    }

    @Test
    void writesNothingWhenTheHarnessSuppliedNoDestination() {
        Path evidence = this.directory.resolve("absent.evidence");
        Optional<String> previous = Optional.ofNullable(System.clearProperty(DESTINATION));
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            new SpringContextEvidence(new SpringApplication(ApplicationSource.class))
                .ready(context, Duration.ZERO);
        } finally {
            restore(previous);
        }

        assertFalse(Files.exists(evidence), "a runtime copy outside Airness verification is inert");
    }

    @Test
    void writesNothingForARunWithNoClassValuedPrimarySource() {
        Path evidence = this.directory.resolve("empty.evidence");

        this.ready(new SpringApplication(), evidence);

        assertFalse(Files.exists(evidence), "a run naming no class proves no production application");
    }

    @Test
    @SneakyThrows
    void refusesAChannelThatMakesNoProgress() {
        ByteBuffer evidence = StandardCharsets.UTF_8.encode("evidence");
        try (WritableByteChannel channel = new StalledChannel()) {
            IOException failure = assertThrows(
                IOException.class,
                () -> SpringContextEvidence.writeFully(channel, evidence),
                "a stalled evidence write must fail instead of spinning forever"
            );
            assertEquals("Evidence channel made no progress", failure.getMessage());
        }
    }

    @Test
    @SneakyThrows
    void publishesTheListenerThroughSpringFactories() {
        ClassLoader loader = SpringContextEvidence.class.getClassLoader();
        try (
            InputStream stream = loader.getResourceAsStream("META-INF/spring.factories")
        ) {
            String content = new String(
                Objects.requireNonNull(stream, "spring.factories is absent").readAllBytes(),
                StandardCharsets.UTF_8
            );
            assertTrue(
                content.contains(SpringContextEvidence.class.getName()),
                "Spring Boot can discover the evidence listener"
            );
        }
    }

    private void ready(SpringApplication application, Path evidence) {
        this.ready(application, evidence, new GenericApplicationContext());
    }

    private void ready(
        SpringApplication application, Path evidence, ConfigurableApplicationContext context
    ) {
        Optional<String> previous = Optional.ofNullable(
            System.setProperty(DESTINATION, evidence.toString())
        );
        try (ConfigurableApplicationContext closing = context) {
            new SpringContextEvidence(application).ready(closing, Duration.ZERO);
        } finally {
            restore(previous);
        }
    }

    /**
     * A ready web application whose chain admits anyone to the one mapping it declares.
     */
    private ConfigurableApplicationContext web() {
        GenericWebApplicationContext context = new GenericWebApplicationContext(new MockServletContext());
        context.registerBean("mapping", RequestMappingHandlerMapping.class);
        context.registerBean(
            "springSecurityFilterChain", FilterChainProxy.class,
            () -> new FilterChainProxy(
                new DefaultSecurityFilterChain(
                    AnyRequestMatcher.INSTANCE,
                    new AuthorizationFilter(
                        RequestMatcherDelegatingAuthorizationManager.builder()
                            .add(
                                AnyRequestMatcher.INSTANCE, (_, _) -> new AuthorizationDecision(true)
                            ).build()
                    )
                )
            )
        );
        context.registerBean(PublicEndpoint.class);
        context.refresh();
        return context;
    }

    /**
     * A ready web application whose controller renders pages and builds no security chain.
     */
    private ConfigurableApplicationContext pages() {
        GenericWebApplicationContext context = new GenericWebApplicationContext(new MockServletContext());
        context.registerBean("mapping", RequestMappingHandlerMapping.class);
        context.registerBean(Pages.class);
        context.refresh();
        return context;
    }

    /**
     * A ready context whose environment turns virtual threads on.
     */
    private static ConfigurableApplicationContext virtual() {
        GenericApplicationContext context = new GenericApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(
            new MapPropertySource("test", Map.of("spring.threads.virtual.enabled", "true"))
        );
        return context;
    }

    private static String runtime(Class<?> source, boolean virtual, String web) {
        return String.join("\t", "runtime", source.getName(), "virtual-threads=" + virtual, "web=" + web);
    }

    private static void restore(Optional<String> previous) {
        previous.ifPresentOrElse(
            value -> System.setProperty(DESTINATION, value),
            () -> System.clearProperty(DESTINATION)
        );
    }

    private enum ApplicationSource {

        PRIMARY
    }

    private enum SecondSource {

        SECONDARY
    }

    private static final class StalledChannel implements WritableByteChannel {

        private final AtomicBoolean open;

        private StalledChannel() {
            this.open = new AtomicBoolean(true);
        }

        @Override
        public int write(ByteBuffer source) {
            assertTrue(source.hasRemaining(), "the listener offered evidence to the channel");
            return 0;
        }

        @Override
        public boolean isOpen() {
            return this.open.get();
        }

        @Override
        public void close() {
            this.open.set(false);
        }
    }

    /**
     * A handler the chain admits, declared for the mapping it registers. It answers the address it was
     * reached at, which no request ever asks for: the evidence this fixture serves puts a request to the
     * authorization chain rather than to a handler.
     */
    @RestController
    static final class PublicEndpoint {

        @GetMapping("/public")
        String open(HttpServletRequest request) {
            return request.getRequestURI();
        }
    }
}

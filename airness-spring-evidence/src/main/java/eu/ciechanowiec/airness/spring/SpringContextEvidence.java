package eu.ciechanowiec.airness.spring;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringApplicationRunListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.util.ClassUtils;

/**
 * Records what each Spring Boot application that reaches ready during tests turned out to be.
 *
 * <p>Spring Boot constructs this listener from {@code spring.factories} for every application run. The
 * Spring parent supplies the destination only to test JVMs, so an accidental runtime copy does nothing
 * and the evidence artifact never changes application behaviour outside verification.
 *
 * <p>Five facts are written. The primary source classes of the run, which say that the production
 * application was started at all, the mappings its security chain leaves open to an anonymous caller,
 * which say what starting it exposed, the beans its security expressions name and the context
 * cannot resolve, which say which guards would have thrown rather than decided, and what in the context
 * signs people in against a password the application checks rather than at an identity provider. How each
 * run executes its work is recorded beside its sources: whether its threads are virtual and which web stack
 * serves it. The addresses at which the application renders a page are recorded wherever the servlet stack
 * maps them, as the route inventory the browser sweep is reconciled with. Template message assessments are
 * also recorded when the Maven manifest is present. Each additional fact is written on its own prefixed
 * line, so a reader looking for an application class still finds one bare line per source and nothing that
 * could be mistaken for one.
 *
 * <p>The second and the fourth fact exist only where a servlet stack and a security chain are on the
 * classpath, and the third only where method security is, which an application with no web layer at all may
 * still have. Asking for any of them anywhere else would link classes that are not there, so each question
 * is put behind a presence test of its own and the class that puts it is loaded only once that test has
 * passed.
 */
public final class SpringContextEvidence implements SpringApplicationRunListener {

    private static final String DESTINATION = "airness.spring.context.evidence.file";
    private static final Lock WRITE_LOCK = new ReentrantLock();

    /**
     * Whether this JVM has the stack whose decisions the open-mapping evidence reads. A project that
     * builds no servlet web application, and one that builds a web application with no security chain,
     * both answer no and neither loads a class that would not resolve.
     */
    private static final boolean SERVLET_SECURITY = present();

    /**
     * Whether this JVM has the servlet stack that maps pages, which the route inventory reads. An
     * application without one answers no and loads no class that would not resolve.
     */
    private static final boolean SERVLET_PAGES = ClassUtils.isPresent(
        "org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping",
        SpringContextEvidence.class.getClassLoader()
    );

    private static final String RUNTIME = "runtime";
    private static final String VIRTUAL_THREADS = "spring.threads.virtual.enabled";

    /**
     * Whether this JVM has the annotations whose expressions the guard evidence reads. A project that
     * builds no method security at all answers no and loads no class that would not resolve.
     */
    private static final boolean METHOD_SECURITY = guarding();

    private final SpringApplication application;

    /**
     * Creates evidence for one Spring application run.
     *
     * @param application the application being run
     * @param arguments   its command-line arguments
     */
    public SpringContextEvidence(SpringApplication application, String... arguments) {
        this.application = Objects.requireNonNull(application, "Spring Boot supplied no application");
        Objects.requireNonNull(arguments, "Spring Boot supplied no application arguments");
    }

    @Override
    public void ready(ConfigurableApplicationContext context, @Nullable Duration timeTaken) {
        Objects.requireNonNull(context, "Spring Boot supplied no ready application context");
        Optional.ofNullable(System.getProperty(DESTINATION))
            .filter(configured -> !configured.isBlank())
            .map(Path::of)
            .ifPresent(destination -> write(destination, this.evidence(context, destination)));
    }

    /**
     * Everything this run proves, in the order a reader of the file meets it.
     *
     * @param context     the ready context
     * @param destination the evidence destination
     * @return the source lines followed by the open-mapping lines and the guard lines, and nothing
     *         for a run that names no class, which proves no production application and is therefore
     *         not evidence of anything
     */
    private List<String> evidence(ConfigurableApplicationContext context, Path destination) {
        List<String> sources = this.sources();
        return sources.isEmpty()
            ? sources
            : Stream.of(
                sources, this.runtime(context, sources), this.decided(context, sources), pages(context, sources),
                messages(context, sources, destination), streaming(context, sources, destination)
            ).flatMap(Collection::stream).toList();
    }

    // The addresses the browser sweep accounts for, asked of the servlet stack only where it is on the
    // classpath, so an application without it loads no class that would not resolve.
    private static List<String> pages(ConfigurableApplicationContext context, Collection<String> sources) {
        return Optional.of(context)
            .filter(_ -> SERVLET_PAGES)
            .map(ready -> SpringHtmlRoutes.rendered(ready, roots(sources)))
            .orElseGet(List::of)
            .stream().distinct().sorted().toList();
    }

    /**
     * How the run executes its work, one line per source: whether the environment it resolved turns virtual
     * threads on, and which web stack the application chose, which a property, a test or the classpath may
     * have decided.
     *
     * @param context the ready context
     * @param sources the primary source class names of the run
     * @return one runtime line per source
     */
    private List<String> runtime(ConfigurableApplicationContext context, Collection<String> sources) {
        boolean virtual = context.getEnvironment().getProperty(VIRTUAL_THREADS, Boolean.class, Boolean.FALSE);
        String web = Optional.ofNullable(this.application.getWebApplicationType())
            .map(type -> type.name().toLowerCase(Locale.ROOT))
            .orElse("undeclared");
        return sources.stream()
            .map(source -> String.join("\t", RUNTIME, source, "virtual-threads=" + virtual, "web=" + web))
            .toList();
    }

    /**
     * Everything the ready context decides that a reader of the source could not, which is what the
     * three prefixed families of line carry.
     *
     * @param context the ready context
     * @param sources the primary source class names of the run
     * @return the open-mapping lines, the refusal line and the native sign-in lines, followed by the guard
     *         lines
     */
    private List<String> decided(ConfigurableApplicationContext context, Collection<String> sources) {
        return Stream.concat(
            this.chain(context, sources).stream(), this.guards(context, sources).stream()
        ).toList();
    }

    private static List<String> messages(
        ConfigurableApplicationContext context, Collection<String> sources, Path destination
    ) {
        boolean available = ClassUtils.isPresent(
            "org.thymeleaf.spring6.SpringTemplateEngine",
            SpringContextEvidence.class.getClassLoader()
        );
        return available ? SpringTemplateMessages.evidence(context, sources, destination) : List.of();
    }

    private static List<String> streaming(
        ConfigurableApplicationContext context,
        Collection<String> sources, Path destination
    ) {
        boolean available = ClassUtils.isPresent(
            "org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody",
            SpringContextEvidence.class.getClassLoader()
        );
        return available ? SpringStreamingTimeouts.evidence(context, sources, destination) : List.of();
    }

    private List<String> sources() {
        return this.application.getAllSources().stream()
            .filter(Class.class::isInstance)
            .map(Class.class::cast)
            .map(Class::getName)
            .distinct()
            .sorted()
            .toList();
    }

    /**
     * What the built chain of the ready context decided, asked for only where the stack that decides
     * it is on the classpath.
     *
     * <p>The three questions are asked under the one gate because all of them are answered by the same
     * chain out of the same classes, and a gate apiece would be several ways of saying that this application
     * does not build a web security chain.
     *
     * @param context the ready context
     * @param sources the primary source class names of the run
     * @return the mappings it leaves open, the address it draws a refusal at and what in it signs people in
     *         natively, and nothing where this application builds no web security chain
     */
    private List<String> chain(ConfigurableApplicationContext context, Collection<String> sources) {
        return SERVLET_SECURITY
            ? Stream.concat(asked(context, roots(sources)).stream(), SpringSignIn.evidence(context, sources).stream())
                .toList()
            : List.of();
    }

    /**
     * Both questions the built chain answers, the second asked of what the first found.
     *
     * @param context the ready context
     * @param roots   the package roots the handlers of the application sit under
     * @return the mappings it leaves open and the address it draws a refusal at
     */
    private static List<String> asked(ConfigurableApplicationContext context, Set<String> roots) {
        List<String> reached = SpringOpenEndpoints.reached(context, roots);
        return Stream.concat(
            reached.stream(), SpringOpenEndpoints.errorDispatch(context, reached).stream()
        ).toList();
    }

    /**
     * The beans the security expressions of the application name and the context cannot resolve, asked
     * for only where the annotations carrying those expressions are on the classpath.
     *
     * @param context the ready context
     * @param sources the primary source class names of the run
     * @return the evidence lines, and nothing where this application guards no method
     */
    private List<String> guards(ConfigurableApplicationContext context, Collection<String> sources) {
        return METHOD_SECURITY ? SpringGuardBeans.unresolved(context, roots(sources)) : List.of();
    }

    /**
     * The package roots the run declares, which the handlers the application owns sit under.
     *
     * @param sources the primary source class names of the run
     * @return one root per source that has one, a source in the default package naming no root and
     *         therefore claiming no handler
     */
    static Set<String> roots(Collection<String> sources) {
        return sources.stream()
            .filter(source -> source.lastIndexOf('.') > 0)
            .map(source -> source.substring(0, source.lastIndexOf('.')))
            .collect(Collectors.toUnmodifiableSet());
    }

    // The three types are named where they are read rather than handed in, because one caller asks this
    // and a list it always passes the same way is the list this question is about.
    private static boolean present() {
        ClassLoader loader = SpringContextEvidence.class.getClassLoader();
        return Stream.of(
            "org.springframework.security.web.FilterChainProxy",
            "org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping",
            "org.springframework.mock.web.MockHttpServletRequest"
        ).allMatch(type -> ClassUtils.isPresent(type, loader));
    }

    // The annotation is named where it is read rather than handed in, for the reason the test above
    // gives. Method security is a family rather than one class, and this is the one every project
    // enabling it writes.
    private static boolean guarding() {
        return ClassUtils.isPresent(
            "org.springframework.security.access.prepost.PreAuthorize",
            SpringContextEvidence.class.getClassLoader()
        );
    }

    private static void write(Path destination, Collection<String> lines) {
        if (lines.isEmpty()) {
            return;
        }
        String content = String.join("\n", lines) + '\n';
        ByteBuffer bytes = StandardCharsets.UTF_8.encode(content);
        WRITE_LOCK.lock();
        try {
            append(destination, bytes);
        } finally {
            WRITE_LOCK.unlock();
        }
    }

    private static void append(Path destination, ByteBuffer bytes) {
        try {
            Files.createDirectories(
                Objects.requireNonNull(destination.toAbsolutePath().getParent(), "Evidence path has no parent")
            );
            appendLocked(destination, bytes);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write Spring context evidence " + destination, exception);
        }
    }

    private static void appendLocked(Path destination, ByteBuffer bytes) throws IOException {
        try (
            FileChannel channel = FileChannel.open(
                destination,
                StandardOpenOption.APPEND,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
            );
            FileLock _ = channel.lock()
        ) {
            writeFully(channel, bytes);
        }
    }

    static void writeFully(WritableByteChannel channel, ByteBuffer bytes) throws IOException {
        while (bytes.hasRemaining()) {
            if (channel.write(bytes) == 0) {
                throw new IOException("Evidence channel made no progress");
            }
        }
    }
}

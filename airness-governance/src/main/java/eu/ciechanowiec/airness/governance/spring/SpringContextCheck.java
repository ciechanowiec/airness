package eu.ciechanowiec.airness.governance.spring;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.java.JavaCode;
import eu.ciechanowiec.airness.governance.java.JavaSources;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Requires current-build evidence that Spring Boot made the production application ready.
 *
 * <p>The evidence comes from Spring Boot's own run lifecycle rather than from a test annotation. A
 * composed annotation, an explicit production application class, and a direct call to
 * {@code SpringApplication.run} therefore mean the same thing here: each counts only when the actual
 * production application was one of the primary sources of a run that reached ready.
 *
 * <p>Requiring the application to start is what makes a second question askable. Once a build must
 * produce a ready context, what that context decided is available to be read, and the mappings it
 * left open to an anonymous caller are read here against the patterns the module says it meant to
 * open. The two rules share a file because they share a guarantee: evidence is only worth judging
 * where its absence is already a failure. How each ready run executed its work is read the same way: the
 * environment it resolved, not a file a profile may override, says whether its threads were virtual, and
 * the application, not its classpath, says which web stack served it. What signs people in is read the same
 * way, because Spring Boot supplies a chain with form login and HTTP Basic to an application that declares no
 * chain, and a user-details service to one with no identity provider on its classpath, and neither is written
 * in any source of the application.
 */
public final class SpringContextCheck {

    private static final String MISSING = "Spring application context not started by this build";
    private static final String OPEN = "Endpoints the security chain admits to an unauthenticated caller";
    private static final String OPENED = "open ";
    private static final String UNKNOWN_BEANS = "Security expressions naming a bean this application does not declare";
    private static final String UNKNOWN_CALLS = "Security expressions calling a method their bean does not have";
    private static final String REFUSALS = "Refusals this application cannot draw for a caller without an account";
    private static final String PLATFORM = "Spring applications not running on virtual threads in a servlet context";
    private static final String RUNTIME = "runtime\t";
    private static final int RUNTIME_FIELDS = 4;
    private static final String NATIVE = "Spring applications signing people in against a password they check";
    private static final String SIGN_IN = "native-sign-in\t";
    private static final int SIGN_IN_FIELDS = 3;
    private static final String USER_DETAILS = "user-details-service=";
    private static final String DELEGATE = "; sign people in at an identity provider through OpenID Connect with"
        + " oauth2Login from spring-boot-starter-security-oauth2-client, whose presence on the classpath also"
        + " stops Spring Boot from supplying a user-details service";

    private final Path evidence;
    private final long started;
    private final List<String> applications;
    private final SpringTypes types;
    private final int sources;

    /**
     * Reads the production sources and the evidence emitted by the test JVM.
     *
     * @param root        repository root used to read source paths consistently
     * @param sourceRoots production source roots of one module
     * @param evidence    file written when Spring Boot reaches ready
     * @param started     Maven session start time in epoch milliseconds
     */
    public SpringContextCheck(
        Path root, Collection<Path> sourceRoots, Path evidence, long started
    ) {
        List<Path> found = JavaSources.under(root, sourceRoots);
        this.evidence = evidence;
        this.started = started;
        this.sources = found.size();
        this.types = SpringTypes.over(root, found);
        this.applications = this.types.carrying(JavaCode.APPLICATION).stream()
            .filter(SpringTypes.Declared::production)
            .map(SpringTypes.Declared::qualifiedName)
            .toList();
    }

    /**
     * How many production Java sources were read.
     *
     * @return source count
     */
    public int scanned() {
        return this.sources;
    }

    /**
     * How many production application classes the module declares.
     *
     * @return application class count
     */
    public int applications() {
        return this.applications.size();
    }

    /**
     * Names the production applications whose ready contexts may supply runtime checks.
     *
     * @return their qualified class names
     */
    public List<String> applicationNames() {
        return List.copyOf(this.applications);
    }

    /**
     * The startup-evidence rule, the open-endpoint rule, and what each of them found.
     *
     * @return the verdict
     */
    public List<Findings> findings() {
        List<String> recorded = this.recorded();
        return List.of(
            new Findings(MISSING, this.missing(recorded)),
            new Findings(PLATFORM, this.platform(recorded)),
            new Findings(NATIVE, this.nativeSignIn(recorded)),
            new Findings(OPEN, SpringEndpointRules.undeclared(opened(recorded), this.types)),
            new Findings(UNKNOWN_BEANS, SpringGuardBeanRules.unknownBeans(recorded)),
            new Findings(UNKNOWN_CALLS, SpringGuardBeanRules.unknownCalls(recorded)),
            new Findings(REFUSALS, SpringRefusalRules.undrawn(recorded))
        );
    }

    /**
     * The lines this build's evidence holds, and nothing where the evidence is absent or stale.
     *
     * @return the recorded lines
     */
    private List<String> recorded() {
        return this.current() ? this.read() : List.of();
    }

    private static List<String> opened(Collection<String> recorded) {
        return recorded.stream().filter(line -> line.startsWith(OPENED)).toList();
    }

    private List<String> missing(Collection<String> recorded) {
        if (this.applications.isEmpty()) {
            return List.of();
        }
        Set<String> ready = Set.copyOf(recorded);
        return this.applications.stream()
            .filter(application -> !ready.contains(application))
            .map(
                application -> application + ": " + this.evidence
                    + " contains no current run that reached ready with this production application"
            ).toList();
    }

    private List<String> platform(Collection<String> recorded) {
        return recorded.stream()
            .filter(line -> line.startsWith(RUNTIME))
            .map(line -> line.split("\t", -1))
            .filter(fields -> fields.length == RUNTIME_FIELDS && this.applications.contains(fields[1]))
            .flatMap(SpringContextCheck::runtimeOffences)
            .distinct()
            .toList();
    }

    private List<String> nativeSignIn(Collection<String> recorded) {
        return recorded.stream()
            .filter(line -> line.startsWith(SIGN_IN))
            .map(line -> line.split("\t", -1))
            .filter(fields -> fields.length == SIGN_IN_FIELDS && this.applications.contains(fields[1]))
            .flatMap(fields -> signIn(fields[2]).map(found -> fields[1] + ": " + found + DELEGATE))
            .distinct()
            .toList();
    }

    // A fact this version does not know is passed over, as evidence lines of every other kind are.
    private static Stream<String> signIn(String fact) {
        return switch (fact) {
            case "form-login" -> Stream.of(
                "a security filter chain of a ready run signs people in with a form posting a password, which"
                    + " formLogin adds, and which Spring Boot adds to the chain it supplies where the"
                    + " application declares none"
            );
            case "http-basic" -> Stream.of(
                "a security filter chain of a ready run signs people in with HTTP Basic, which httpBasic adds,"
                    + " and which Spring Boot adds to the chain it supplies where the application declares none"
            );
            default -> Stream.of(fact)
                .filter(named -> named.startsWith(USER_DETAILS))
                .map(
                    named -> "a ready run holds the user-details service " + named.substring(USER_DETAILS.length())
                        + ", which checks passwords the application keeps, and which Spring Boot supplies,"
                        + " holding a user whose password it prints at startup, where no identity provider"
                        + " is on the classpath"
                );
        };
    }

    private static Stream<String> runtimeOffences(String... fields) {
        String application = fields[1];
        Stream<String> platform = "virtual-threads=true".equals(fields[2])
            ? Stream.empty()
            : Stream.of(
                application + ": a ready run executed its work on platform threads; set"
                    + " spring.threads.virtual.enabled=true in the configuration every profile inherits"
            );
        Stream<String> reactive = "web=reactive".equals(fields[RUNTIME_FIELDS - 1])
            ? Stream.of(
                application + ": a ready run was served by the reactive stack; serve it with"
                    + " spring-boot-starter-web, or set spring.main.web-application-type=none"
            )
            : Stream.empty();
        return Stream.concat(platform, reactive);
    }

    private boolean current() {
        return Files.isRegularFile(this.evidence) && modified(this.evidence) >= this.started;
    }

    private List<String> read() {
        try {
            return Files.readAllLines(this.evidence).stream()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read Spring context evidence " + this.evidence, exception);
        }
    }

    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the age of " + file, exception);
        }
    }
}

package eu.ciechanowiec.airness.governance.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class SpringContextCheckTest {

    private static final String SOURCE = "Application.java";
    private static final String APPLICATION = """
        package sample;

        @SpringBootApplication(proxyBeanMethods = false)
        public final class Application {
        }
        """;
    private static final String PLAIN = """
        package sample;

        public final class Plain {
        }
        """;
    private static final String SECURITY = """
        package sample;

        public final class Security {

            SecurityFilterChain chain(HttpSecurity http) throws Exception {
                return http
                    .authorizeHttpRequests(
                        registry -> registry
                            .requestMatchers("/api/orders/{id}").permitAll()
                            .anyRequest().authenticated()
                    )
                    .build();
            }
        }
        """;

    @Test
    @SneakyThrows
    void passesOverAModuleWithNoApplicationClass() {
        Path root = this.source("Plain.java", PLAIN);
        SpringContextCheck check = this.check(root, root.resolve("missing"), Long.MAX_VALUE);

        assertTrue(Verdicts.clean(check.findings()), "a Spring library has no application to start");
    }

    @Test
    @SneakyThrows
    void reportsAnApplicationWithNoEvidence() {
        Path root = this.source(SOURCE, APPLICATION);
        SpringContextCheck check = this.check(root, root.resolve("missing"), 0);

        assertEquals(
            1, offences(check).size(), "a production application needs one ready run from this build"
        );
    }

    @Test
    @SneakyThrows
    void acceptsCurrentEvidenceNamingTheProductionApplication() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(root, "sample.Application\n");
        long started = Files.getLastModifiedTime(evidence).toMillis();

        assertTrue(
            Verdicts.clean(this.check(root, evidence, started).findings()),
            "the production application was a source of a run that reached ready"
        );
    }

    @Test
    @SneakyThrows
    void rejectsAReadyRunUsingOnlyTestConfiguration() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(root, "sample.TestConfiguration\n");

        assertEquals(
            1, offences(this.check(root, evidence, 0)).size(),
            "a narrow ready context does not prove the production component scan"
        );
    }

    @Test
    @SneakyThrows
    void rejectsEvidenceFromAnEarlierMavenSession() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(root, "sample.Application\n");
        Files.setLastModifiedTime(evidence, FileTime.fromMillis(1));

        assertEquals(
            1, offences(this.check(root, evidence, 2)).size(),
            "an old startup cannot stand in for tests from this build"
        );
    }

    @Test
    @SneakyThrows
    void readsAnApplicationInTheDefaultPackage() {
        Path root = this.source(SOURCE, APPLICATION.replace("package sample;\n\n", ""));
        Path evidence = this.evidence(root, "Application\n");

        assertTrue(
            Verdicts.clean(this.check(root, evidence, 0).findings()),
            "the source parser keeps a default-package name whole"
        );
    }

    @Test
    @SneakyThrows
    void reportsAnOpenMappingTheModuleNamesNowhere() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(root, "sample.Application\nopen GET /api/orders/{id}\n");

        assertEquals(
            1, open(this.check(root, evidence, 0)).size(),
            "a mapping the chain left open and the module never declared is reported"
        );
    }

    @Test
    @SneakyThrows
    void acceptsAnOpenMappingTheModuleNames() {
        Path root = this.source(SOURCE, APPLICATION);
        this.writeSecurity(root);
        Path evidence = this.evidence(root, "sample.Application\nopen GET /api/orders/{id}\n");

        assertTrue(
            Verdicts.clean(this.check(root, evidence, 0).findings()),
            "the module named the pattern its chain leaves open"
        );
    }

    @Test
    @SneakyThrows
    void readsNoOpenMappingOutOfEvidenceFromAnEarlierMavenSession() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(root, "sample.Application\nopen GET /api/orders/{id}\n");
        Files.setLastModifiedTime(evidence, FileTime.fromMillis(1));

        assertTrue(
            open(this.check(root, evidence, 2)).isEmpty(),
            "what an earlier build observed is not what this build exposes"
        );
    }

    @Test
    @SneakyThrows
    void reportsAReadyRunOnPlatformThreads() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(
            root, "sample.Application\nruntime\tsample.Application\tvirtual-threads=false\tweb=servlet\n"
        );
        long started = Files.getLastModifiedTime(evidence).toMillis();

        List<String> offences = platform(this.check(root, evidence, started));

        assertEquals(1, offences.size(), "a ready run on platform threads is reported");
        assertTrue(offences.getFirst().contains("spring.threads.virtual.enabled=true"), "the offence names the key");
    }

    @Test
    @SneakyThrows
    void reportsAReadyRunServedByTheReactiveStack() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(
            root, "sample.Application\nruntime\tsample.Application\tvirtual-threads=true\tweb=reactive\n"
        );
        long started = Files.getLastModifiedTime(evidence).toMillis();

        List<String> offences = platform(this.check(root, evidence, started));

        assertEquals(1, offences.size(), "a ready run on the reactive stack is reported");
        assertTrue(offences.getFirst().contains("spring-boot-starter-web"), "the offence names the replacement");
    }

    @Test
    @SneakyThrows
    void acceptsVirtualRunsServedByServletOrNothingAndPassesOverTestConfiguration() {
        Path root = this.source(SOURCE, APPLICATION);
        Path evidence = this.evidence(
            root, """
                sample.Application
                runtime\tsample.Application\tvirtual-threads=true\tweb=servlet
                sample.Application
                runtime\tsample.Application\tvirtual-threads=true\tweb=none
                sample.TestConfiguration
                runtime\tsample.TestConfiguration\tvirtual-threads=false\tweb=reactive
                """
        );
        long started = Files.getLastModifiedTime(evidence).toMillis();

        assertTrue(
            Verdicts.clean(this.check(root, evidence, started).findings()),
            "only a run of the production application is judged, and these ran on virtual threads"
        );
    }

    @SneakyThrows
    private Path source(String name, CharSequence content) {
        Path root = new GitFixture("spring-context-" + name.replace(".java", "")).root();
        Path source = root.resolve("src/main/java/sample").resolve(name);
        Files.createDirectories(source.getParent());
        Files.writeString(source, content);
        return root;
    }

    @SneakyThrows
    private Path evidence(Path root, CharSequence content) {
        Path evidence = root.resolve("target/airness/spring-context.evidence");
        Files.createDirectories(evidence.getParent());
        return Files.writeString(evidence, content);
    }

    private SpringContextCheck check(Path root, Path evidence, long started) {
        return new SpringContextCheck(
            root, List.of(root.resolve("src/main/java")), evidence, started
        );
    }

    // What is written is named here rather than handed in, because one test writes one file and a
    // parameter that never varies says nothing about either.
    @SneakyThrows
    private void writeSecurity(Path root) {
        Files.writeString(root.resolve("src/main/java/sample").resolve("Security.java"), SECURITY);
    }

    private static List<String> offences(SpringContextCheck check) {
        return Verdicts.offences(check.findings(), "context not started");
    }

    private static List<String> platform(SpringContextCheck check) {
        return Verdicts.offences(check.findings(), "not running on virtual threads");
    }

    private static List<String> open(SpringContextCheck check) {
        return Verdicts.offences(check.findings(), "admits to an unauthenticated caller");
    }
}

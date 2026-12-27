package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Findings;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringArchiveTest {

    @Test
    void theRepackagedArchiveCarriesTheAnnotationsTheContainerReads() {
        assertTrue(Run.LISTING.matches("jspecify"), Run.LISTING::toString);
    }

    @Test
    void contextEvidenceStaysOutOfTheApplicationArchive() {
        assertFalse(Run.LISTING.matches("airness-spring-evidence"), Run.LISTING::toString);
    }

    @Test
    void theRepackagedArchiveLeavesOutWhatTheModuleNeedsOnlyToCompile() {
        assertFalse(Run.LISTING.matches("lombok|airness-annotations"), Run.LISTING::toString);
    }

    @Test
    void theNoticesAndTheSbomNameWhatTheSpringBootPluginAdds() {
        Consumer application = Run.CONSUMER;
        assertAll(
            Stream.of("spring-boot-loader", "spring-boot-jarmode-tools").map(
                added -> () -> assertTrue(
                    application.fileMatches(
                        "target/airness/notices/THIRD-PARTY-NOTICES.txt", "org[.]springframework[.]boot:" + added
                    ) && application.fileMatches("target/bom.json", "pkg:maven/org[.]springframework[.]boot/" + added),
                    added
                )
            )
        );
    }

    @Test
    void theRepackagedArchiveStartsFromAPackagePrivateMain() {
        assertTrue(Run.STARTED.matches("Started Application"), Run.STARTED::toString);
    }

    /**
     * The archive the full verification of the spring consumer repackaged, listed and then started, once, when the
     * first test reaches it.
     */
    private static final class Run {

        private static final String APPLICATION = "spring_application";
        private static final Duration STARTUP = Duration.ofSeconds(90);
        private static final Duration POLL = Duration.ofSeconds(1);
        private static final Duration STOP = Duration.ofSeconds(30);
        private static final Pattern SETTLED = Pattern.compile("Started Application|Application run failed");

        private static final Consumer CONSUMER = SpringBuildFixtures.verified();
        private static final Path ARCHIVE = CONSUMER.directory().resolve("target/spring-app-1.0.0.jar");
        private static final Execution LISTING = CONSUMER.run(
            "spring_archive", List.of("unzip", "-l", ARCHIVE.toString())
        );
        private static final Execution STARTED = started();

        // The application serves until it is stopped, so it runs until it reports that it started or failed to, or
        // the startup deadline passes, and is then stopped.
        @SneakyThrows
        private static Execution started() {
            Path log = Harness.executionLogs().resolve(APPLICATION + ".log");
            Process process = new ProcessBuilder(
                Harness.onPath("java").toString(), "-jar", ARCHIVE.toString(), "--server.port=0",
                "--spring.main.banner-mode=off"
            ).directory(CONSUMER.directory().toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                Instant deadline = Instant.now().plus(STARTUP);
                boolean waiting = true;
                while (waiting) {
                    waiting = !settled(log) && Instant.now().isBefore(deadline) && !process.waitFor(POLL);
                }
            } finally {
                stop(process);
            }
            return new Execution(APPLICATION, process.exitValue(), Files.readAllLines(log), Findings.NONE);
        }

        @SneakyThrows
        private static boolean settled(Path log) {
            return Files.readAllLines(log).stream().anyMatch(line -> SETTLED.matcher(line).find());
        }

        @SneakyThrows
        private static void stop(Process process) {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
            if (!process.waitFor(STOP)) {
                process.destroyForcibly();
                process.waitFor();
            }
        }
    }
}

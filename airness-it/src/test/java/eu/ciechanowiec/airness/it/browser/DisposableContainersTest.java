package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Findings;
import eu.ciechanowiec.airness.it.Harness;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("browser")
@ResourceLock("browser")
class DisposableContainersTest {

    @Test
    void theWrappedCommandReachesADisposablePostgresqlOnAPortDockerChose() {
        assertEquals(0, Run.REACHED.status(), Run.REACHED::toString);
    }

    @Test
    void theRunRemovesTheContainersItStarted() {
        assertTrue(Run.LEFT_AFTER_RUN.isEmpty(), Run.LEFT_AFTER_RUN);
    }

    @Test
    void aRunStoppedBySigtermPassesTheSignalOnAndAnswersWithIt() {
        assertTrue(Run.TERMINATED.status() == 143 && Run.TERMINATED_HELD, Run.TERMINATED::toString);
    }

    @Test
    void aStoppedRunRemovesTheContainersItStarted() {
        assertTrue(Run.LEFT_AFTER_STOP.isEmpty(), Run.LEFT_AFTER_STOP);
    }

    @Test
    void theGuardRemovesTheContainersOfARunKilledOutright() {
        assertTrue(Run.KILLED_HELD && Run.LEFT_AFTER_KILL.isEmpty(), () -> Run.LEFT_AFTER_KILL + " " + Run.KILLED);
    }

    /**
     * The disposable services a test wrapper starts through the installed {@code @airness/node}, run once and in this
     * order when the first test reaches them: a command that reaches a PostgreSQL of its own run on a port Docker
     * chose, a run stopped by SIGTERM, whose containers are removed all the same, and a run killed outright, whose
     * guard removes them. The wrapper and its probe live in the scratch directory, outside any governed tree.
     */
    private static final class Run {

        // How long a run is given to start its services and the probe to report that it holds them, how often the
        // wait asks, how long a stopped run is given to end, and how long the guard of a killed run is given.
        private static final Duration HOLD = Duration.ofMinutes(3);
        private static final Duration POLL = Duration.ofSeconds(1);
        private static final Duration STOP = Duration.ofMinutes(2);
        private static final Duration GUARD = Duration.ofSeconds(20);
        private static final String KILLED_LEFT = "service_leftovers_killed";

        private static final Consumer FIXTURE = JavaWebFixtures.application();
        // The containers of this suite's runs carry a project name only this suite uses, so that another suite on the
        // machine, such as one of another worktree, neither shows here nor is taken for a leftover of this one.
        private static final String PROJECT = "airness-it-services-" + Harness.scratch().getFileName().toString()
            .replaceFirst("^[.]airness-it-", "").toLowerCase(Locale.ROOT);
        private static final Path WRAPPER = staged("service-wrapper.mjs");
        private static final Path PROBE = staged("service-probe.mjs");
        private static final Path HOLDING = Harness.scratch().resolve("service-holding");
        private static final Execution REACHED = Execution.run(
            "service_wrapper", Harness.scratch(), environment(), wrapped()
        );
        private static final String LEFT_AFTER_RUN = leftovers("service_leftovers_run");
        private static final Execution TERMINATED = terminated();
        private static final boolean TERMINATED_HELD = Files.exists(HOLDING);
        private static final String LEFT_AFTER_STOP = leftovers("service_leftovers_stopped");
        private static final Execution KILLED = killed();
        private static final String LEFT_AFTER_KILL = leftAfterKill();
        private static final boolean KILLED_HELD = Files.exists(HOLDING);

        @SneakyThrows
        private static Path staged(String name) {
            Path target = Harness.scratch().resolve(name);
            return Files.copy(Harness.fixture("java-web/" + name), target, StandardCopyOption.REPLACE_EXISTING);
        }

        private static Map<String, String> environment() {
            return Map.of(
                "AIRNESS_IT_FIXTURE", FIXTURE.directory().toString(), "AIRNESS_IT_SERVICES_PROJECT", PROJECT
            );
        }

        private static List<String> wrapped(String... probeArguments) {
            String node = Harness.onPath("node").toString();
            return Stream.concat(
                Stream.of(node, WRAPPER.toString(), "--", node, PROBE.toString()), Stream.of(probeArguments)
            ).toList();
        }

        // The containers the runs left behind: nothing once each run removed its own. A Docker that cannot be asked
        // answers with its error instead, which fails the check rather than passing it as nothing left.
        private static String leftovers(String id) {
            Execution listed = Execution.run(
                id, Harness.scratch(), Map.of(), List.of(
                    "docker", "ps", "--all", "--filter", "name=" + PROJECT + "-", "--format", "{{.Names}} {{.Status}}"
                )
            );
            return String.join(System.lineSeparator(), listed.lines()).strip();
        }

        // A run that holds its services until the probe it started reports holding them, or ends first.
        @SneakyThrows
        private static Process holding(String id) {
            Files.deleteIfExists(HOLDING);
            Path log = Harness.executionLogs().resolve(id + ".log");
            ProcessBuilder builder = new ProcessBuilder(wrapped(HOLDING.toString()))
                .directory(Harness.scratch().toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().putAll(environment());
            Process process = builder.start();
            Instant deadline = Instant.now().plus(HOLD);
            boolean waiting = true;
            while (waiting) {
                waiting = !Files.exists(HOLDING) && Instant.now().isBefore(deadline) && !process.waitFor(POLL);
            }
            return process;
        }

        @SneakyThrows
        private static Execution ended(String id, Process process) {
            List<String> lines = Files.readAllLines(Harness.executionLogs().resolve(id + ".log"));
            return new Execution(id, process.exitValue(), lines, Findings.NONE);
        }

        // SIGTERM, which the wrapper passes on to the command it runs and answers with once its containers are gone.
        @SneakyThrows
        private static Execution terminated() {
            String id = "service_wrapper_terminated";
            Process process = holding(id);
            process.destroy();
            if (!process.waitFor(STOP)) {
                process.destroyForcibly();
                process.waitFor();
            }
            return ended(id, process);
        }

        // A wrapper ended by SIGKILL removes nothing itself, as one ended with the process group a package manager
        // runs it in does not, so it is the run's guard that removes the container, within moments and without
        // waiting for a later run.
        @SneakyThrows
        private static Execution killed() {
            String id = "service_wrapper_killed";
            Process process = holding(id);
            process.destroyForcibly();
            process.waitFor();
            return ended(id, process);
        }

        // The containers the killed run left once its guard had the time to remove them, asked again after each
        // container event the daemon reports. The probe the killed wrapper started outlives it and is ended here.
        @SneakyThrows
        private static String leftAfterKill() {
            Instant deadline = Instant.now().plus(GUARD);
            Process events = new ProcessBuilder(
                "docker", "events", "--filter", "type=container", "--until", String.valueOf(deadline.getEpochSecond())
            ).redirectErrorStream(true).start();
            try (BufferedReader reader = events.inputReader(StandardCharsets.UTF_8)) {
                String left = leftovers(KILLED_LEFT);
                Iterator<String> lines = reader.lines().iterator();
                while (!left.isEmpty() && lines.hasNext()) {
                    lines.next();
                    left = leftovers(KILLED_LEFT);
                }
                return left.isEmpty() ? left : leftovers(KILLED_LEFT);
            } finally {
                events.destroyForcibly();
                endProbe();
            }
        }

        private static void endProbe() {
            Execution.run("service_probe_ended", Harness.scratch(), Map.of(), List.of("pkill", "-f", PROBE.toString()));
        }
    }
}

package eu.ciechanowiec.airness.it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Maven builds of a consumer under environment variables of the case's own, as a shell case builds after exporting or
 * unsetting them, each collecting the findings its analyzers reported, as {@link Consumer#maven} does.
 */
@UtilityClass
final class EnvironmentBuilds {

    /**
     * Builds the project with Maven, with variables set beside the inherited ones.
     *
     * @param consumer    the project
     * @param id          the name the execution's log is written under, unique within the run
     * @param environment the variables set for the build
     * @param arguments   the goals, phases and options of the build
     * @return the finished build
     */
    static Execution maven(Consumer consumer, String id, Map<String, String> environment, String... arguments) {
        return build(consumer, id, environment, Stream.concat(mavenCommand(), Stream.of(arguments)).toList());
    }

    /**
     * Builds the project with Maven, with variables removed from the inherited ones, as {@code env -u} removes them.
     *
     * @param consumer  the project
     * @param id        the name the execution's log is written under, unique within the run
     * @param removed   the names of the variables the build does not see
     * @param arguments the goals, phases and options of the build
     * @return the finished build
     */
    static Execution mavenWithout(Consumer consumer, String id, List<String> removed, String... arguments) {
        Stream<String> unset = removed.stream().flatMap(name -> Stream.of("-u", name));
        List<String> command = Stream.of(Stream.of("env"), unset, mavenCommand(), Stream.of(arguments))
            .flatMap(stream -> stream).toList();
        return build(consumer, id, Map.of(), command);
    }

    private static Stream<String> mavenCommand() {
        return Stream.of("mvn", "--batch-mode", "--no-transfer-progress");
    }

    @SneakyThrows
    private static Execution build(Consumer project, String id, Map<String, String> set, List<String> command) {
        Path marker = Files.createDirectories(Harness.executionLogs()).resolve(id + ".started");
        Files.deleteIfExists(marker);
        Files.createFile(marker);
        Map<String, String> variables = new HashMap<>(set);
        variables.put("MAVEN_ARGS", Harness.mavenArguments());
        Execution built = Execution.run(id, project.directory(), variables, command);
        return built.withFindings(Findings.collect(id, project.directory(), marker));
    }
}

package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class DockerCheckExitCodesTest {

    /**
     * The codes a scanner or Docker uses for a failure: a generic error, a usage error, and the codes
     * {@code docker run} returns when the daemon, the command or its start fails.
     */
    private static final Set<Integer> FAILURES = Set.of(0, 1, 2, 125, 126, 127);

    @Test
    void givesEveryScannerAFindingsCodeNoFailureUses() {
        List<AbstractDockerCheckMojo> checks = dockerChecks();

        assertEquals(
            List.of("QodanaMojo", "ScanSecretsMojo"),
            checks.stream().map(check -> check.getClass().getSimpleName()).sorted().toList(),
            "every Docker check is held to the rule"
        );
        assertEquals(
            List.of(),
            checks.stream().filter(check -> FAILURES.contains(check.findingsCode()))
                .map(check -> check.getClass().getSimpleName() + " exits with " + check.findingsCode()).toList(),
            "a findings code a failure also uses passes a broken scan as findings"
        );
    }

    @SneakyThrows
    private static List<AbstractDockerCheckMojo> dockerChecks() {
        String packageName = AbstractDockerCheckMojo.class.getPackageName();
        URI location = AbstractDockerCheckMojo.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        Path classes = Path.of(location).resolve(packageName.replace('.', '/'));
        try (Stream<Path> files = Files.list(classes)) {
            return files.map(file -> file.getFileName().toString())
                .filter(name -> name.endsWith(".class") && !name.contains("$"))
                .map(name -> load(packageName + "." + name.replace(".class", "")))
                .filter(AbstractDockerCheckMojo.class::isAssignableFrom)
                .filter(type -> !Modifier.isAbstract(type.getModifiers()))
                .map(DockerCheckExitCodesTest::instance)
                .toList();
        }
    }

    @SneakyThrows
    private static Class<?> load(String name) {
        return Class.forName(name, false, AbstractDockerCheckMojo.class.getClassLoader());
    }

    @SneakyThrows
    private static AbstractDockerCheckMojo instance(Class<?> type) {
        return (AbstractDockerCheckMojo) type.getDeclaredConstructor().newInstance();
    }
}

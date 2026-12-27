package eu.ciechanowiec.airness.maven.java;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;

/**
 * The JARs a module installs and deploys beside its own artifact, each under a classifier.
 */
@UtilityClass
public final class AttachedArchives {

    private static final Set<String> DOCUMENTATION = Set.of("sources", "javadoc", "test-sources", "test-javadoc");
    private static final String TESTS = "tests";
    private static final String TEST_JAR = "test-jar";
    private static final String JAR = ".jar";

    /**
     * The attached JARs that ship code.
     *
     * @param attached what the module attached while it was packaged
     * @return the attached JARs other than the sources and Javadoc archives
     */
    public static List<Archive> of(Collection<Artifact> attached) {
        return attached.stream()
            .filter(artifact -> !DOCUMENTATION.contains(classifier(artifact)))
            .flatMap(artifact -> archive(artifact).stream()).toList();
    }

    private static Optional<Archive> archive(Artifact artifact) {
        return Optional.ofNullable(artifact.getFile()).map(File::toPath)
            .filter(file -> file.toString().endsWith(JAR) && Files.isRegularFile(file))
            .map(file -> new Archive(file, tests(artifact)));
    }

    private static boolean tests(Artifact artifact) {
        return TESTS.equals(classifier(artifact)) || TEST_JAR.equals(artifact.getType());
    }

    private static String classifier(Artifact artifact) {
        return Optional.ofNullable(artifact.getClassifier()).orElse("");
    }

    /**
     * One attached JAR.
     *
     * @param file  the archive
     * @param tests whether it holds the module's test output
     */
    public record Archive(Path file, boolean tests) {
    }
}

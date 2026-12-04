package eu.ciechanowiec.airness.governance;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * The two compiled output directories of one module, main and test.
 *
 * <p>Held together because every check that reads one reads the other to tell them apart. A class file
 * under both is production output that the tests also compile against, and a class file under the test
 * directory alone is test-only output. Passing the two separately invites a call site that supplies
 * them in the wrong order, which no compiler catches while both are a {@link Path}.
 *
 * @param main compiled production-output directory
 * @param test compiled test-output directory
 */
public record ModuleOutput(Path main, Path test) {

    /**
     * The suffix of a compiled class file, which every check of a module's output reads by.
     */
    public static final String CLASS_SUFFIX = ".class";

    /**
     * Every file under a directory of a module's sources or output whose name ends with a suffix, sorted.
     *
     * @param root   the directory, which may be absent
     * @param suffix the suffix, empty for every file
     * @return the files, none when the directory is absent
     */
    @SneakyThrows
    public static List<Path> files(Path root, String suffix) {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile).filter(path -> path.toString().endsWith(suffix)).sorted()
                .toList();
        }
    }
}

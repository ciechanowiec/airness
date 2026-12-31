package eu.ciechanowiec.airness.maven.opentofu;

import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The modules of the repository that a configuration file calls, or that a run of a test file names.
 */
@UtilityClass
public final class CalledModules {

    private static final Pattern LOCAL = Pattern.compile("\\.{1,2}/.*");

    /**
     * Reads the calls of one file.
     *
     * @param file   the configuration or test file
     * @param module the directory OpenTofu reads a local {@code source} from
     * @return the directory of each module called by a local {@code source}
     */
    public static Stream<Path> of(Path file, Path module) {
        Block source = Block.read(file);
        return Stream.concat(source.all(Block.MODULE), source.all("run").flatMap(run -> run.all(Block.MODULE)))
            .map(call -> call.literal("source")).filter(called -> LOCAL.matcher(called).matches())
            .map(called -> module.resolve(called).normalize());
    }
}

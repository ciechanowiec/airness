package eu.ciechanowiec.airness.maven.opentofu;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * The variables the committed files OpenTofu reads by itself set in a module, whose defaults therefore don't hold.
 */
@UtilityClass
public final class AssignedVariables {

    private static final Pattern AUTOMATIC = Pattern.compile("(?:terraform|.+\\.auto)\\.tfvars(?:\\.json)?");

    /**
     * Reads the names.
     *
     * @param module the directory of the module
     * @param files  the committed files
     * @return the names of the variables
     */
    public static Set<String> of(Path module, Collection<Path> files) {
        return files.stream().filter(file -> module.equals(file.getParent()))
            .filter(file -> AUTOMATIC.matcher(String.valueOf(file.getFileName())).matches())
            .flatMap(file -> Block.read(file).names()).collect(Collectors.toUnmodifiableSet());
    }
}

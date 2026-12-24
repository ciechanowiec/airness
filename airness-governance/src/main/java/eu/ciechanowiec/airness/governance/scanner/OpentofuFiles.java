package eu.ciechanowiec.airness.governance.scanner;

import java.nio.file.Path;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * Which files of a repository are OpenTofu configuration, decided once for the check that reads them and for the
 * managed files that name the OpenTofu release.
 */
@UtilityClass
public final class OpentofuFiles {

    /**
     * Whether a file declares part of a module.
     *
     * @param file the file
     * @return whether its name ends in {@code .tf} or {@code .tf.json}
     */
    public static boolean configuration(Path file) {
        String name = Optional.ofNullable(file.getFileName()).map(Path::toString).orElse("");
        return name.endsWith(".tf") || name.endsWith(".tf.json");
    }
}

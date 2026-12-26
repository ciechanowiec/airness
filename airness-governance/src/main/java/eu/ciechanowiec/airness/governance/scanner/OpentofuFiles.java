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

    private static final String LOCK = ".terraform.lock.hcl";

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

    /**
     * Whether a file pins the providers of a module.
     *
     * @param file the file
     * @return whether it is the lock file {@code tofu init} writes
     */
    public static boolean lock(Path file) {
        return Optional.ofNullable(file.getFileName()).map(Path::toString).filter(LOCK::equals).isPresent();
    }
}

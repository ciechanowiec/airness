package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.maven.node.registry.HarnessLock;
import java.nio.file.Path;

/**
 * A lockfile a build judges or refreshes, and where the output of its refresh goes.
 *
 * @param lock the lockfile beside the packages a registry serves its project
 * @param logs the directory the output of pnpm goes to
 */
record ServedLock(HarnessLock lock, Path logs) {
}

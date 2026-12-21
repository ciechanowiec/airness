package eu.ciechanowiec.airness.it.scanners;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The staged trees a scanner keeps when it reports a finding or fails, and names in its log.
 */
@UtilityClass
final class ScannerEvidence {

    private static final String NAMED = "Scanner evidence: ";

    /**
     * Removes every staged tree an execution named, once the case has read what it needed. Each must be a direct
     * child of the scanner cache, which no other execution shares with it, so nothing else is removed.
     *
     * @param execution the execution that provoked a finding or a failure on purpose
     * @throws IllegalStateException when the execution named a tree outside the cache
     */
    @SneakyThrows
    static void discard(Execution execution) {
        Path cache = Path.of(System.getProperty("user.home"), ".cache", "airness", "scan");
        List<Path> trees = execution.lines().stream().filter(line -> line.contains(NAMED))
            .map(line -> line.substring(line.lastIndexOf(NAMED) + NAMED.length()).strip())
            .filter(tree -> !tree.isEmpty()).map(Path::of).toList();
        for (Path tree : trees) {
            boolean inside = tree.normalize().equals(tree) && cache.equals(tree.getParent());
            if (!inside) {
                throw new IllegalStateException(
                    "execution " + execution.id() + " named a scanner tree outside the cache: " + tree
                );
            }
            Harness.delete(tree);
        }
    }
}

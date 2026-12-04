package eu.ciechanowiec.airness.governance.java;

import eu.ciechanowiec.airness.governance.Findings;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * No package of a module holds more source files than one package can cover.
 *
 * <p>A package covers one area, and the parts that cover the more specific areas within it sit in packages
 * beneath it. A package that keeps growing sideways stops covering one area: its classes start to carry the
 * area they belong to in a prefix of their names instead of in a package, and a reader has to tell the areas
 * apart by name. The count is the part of that a check can see.
 *
 * <p>Each directory is counted on its own, so a main package and the test package of the same name are two
 * counts, as they are two directories. A {@code package-info} or {@code module-info} declares no type and is
 * not counted.
 */
public final class PackageSizeCheck {

    /**
     * The most Java source files one package directory may hold.
     */
    public static final int LIMIT = 40;

    private static final String OVERSIZED = "Packages hold more than " + LIMIT
        + " Java files, so each covers more than one area; split it into packages for the specific areas within it";
    private static final List<String> DECLARATIONS = List.of("package-info.java", "module-info.java");

    private final Map<Path, Long> sizes;
    private final int sources;

    /**
     * Reads the sources of the given roots and counts them per directory.
     *
     * @param root        the working tree root
     * @param sourceRoots the directories whose Java sources are read
     */
    public PackageSizeCheck(Path root, Collection<Path> sourceRoots) {
        List<Path> found = JavaSources.under(root, sourceRoots);
        this.sources = found.size();
        this.sizes = found.stream()
            .filter(source -> !DECLARATIONS.contains(String.valueOf(source.getFileName())))
            .map(source -> root.relativize(Objects.requireNonNull(source.getParent())))
            .collect(Collectors.groupingBy(Function.identity(), TreeMap::new, Collectors.counting()));
    }

    /**
     * How many sources the check read, which a caller refuses when it is zero.
     *
     * @return the number of Java sources in scope
     */
    public int scanned() {
        return this.sources;
    }

    /**
     * The one rule, with one offence per package directory above the limit.
     *
     * @return the verdict
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(
                OVERSIZED, this.sizes.entrySet().stream().filter(size -> size.getValue() > LIMIT)
                    .map(size -> size.getKey().toString().replace('\\', '/') + " holds " + size.getValue())
                    .toList()
            )
        );
    }
}

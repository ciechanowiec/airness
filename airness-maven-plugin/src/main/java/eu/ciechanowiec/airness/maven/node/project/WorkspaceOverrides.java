package eu.ciechanowiec.airness.maven.node.project;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * The {@code overrides} of a {@code pnpm-workspace.yaml}, each of which replaces a dependency wherever it occurs.
 */
@UtilityClass
public final class WorkspaceOverrides {

    // What pnpm reads as the end of a parent. A greater-than sign after an at sign, a blank or a bar opens a range.
    private static final Pattern PARENT = Pattern.compile("[^ |@]>");

    /**
     * The packages an override replaces for every dependent, such as {@code left-pad} by the key {@code left-pad@<2}.
     * An override scoped to a parent, such as {@code parent@1.0.0>child}, replaces no dependency an importer names
     * itself, so it is left out.
     *
     * @param project the directory that holds the {@code pnpm-workspace.yaml}, which need not exist
     * @return the names of the packages
     */
    public static Set<String> names(Path project) {
        Path file = project.resolve(PnpmWorkspace.FILE);
        return Files.isRegularFile(file)
            ? PnpmWorkspace.mapping(PnpmWorkspace.settings(file).get("overrides")).keySet().stream()
                .map(String::valueOf).filter(key -> !PARENT.matcher(key).find())
                .map(WorkspaceOverrides::name).collect(Collectors.toUnmodifiableSet())
            : Set.of();
    }

    // The at sign of a scope opens the name, and any other one ends it.
    private static String name(String key) {
        int range = key.indexOf('@', 1);
        return range < 0 ? key : key.substring(0, range);
    }
}

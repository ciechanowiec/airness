package eu.ciechanowiec.airness.maven.toolchain.manifest;

import java.util.Arrays;
import java.util.Locale;

/**
 * Where the installer installs a tool, as the {@code scope} key of the toolchain manifest names it.
 */
public enum ToolScope {

    /**
     * On every machine, the dev container included.
     */
    EVERYWHERE,

    /**
     * Inside the dev container alone.
     */
    DEVCONTAINER,

    /**
     * Nowhere: the system the dev container image is built from, which is fetched rather than installed.
     */
    IMAGE;

    /**
     * The scope a manifest value names.
     *
     * @param name the value, such as {@code devcontainer}
     * @return the scope
     * @throws IllegalArgumentException when no scope has that name
     */
    public static ToolScope named(String name) {
        return Arrays.stream(values())
            .filter(scope -> scope.name().toLowerCase(Locale.ROOT).equals(name))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("The toolchain manifest names no scope " + name));
    }
}

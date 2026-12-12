package eu.ciechanowiec.airness.maven.toolchain;

/**
 * Asks the tools a build runs with for their releases.
 */
interface ToolProbe {

    /**
     * The release of a tool the build runs with.
     *
     * @param tool the tool, as the toolchain manifest names it
     * @return the release, or why the tool named none
     */
    ToolAnswer version(String tool);

    /**
     * The release of the Docker daemon the build's Docker client reaches.
     *
     * @return the release, or why no daemon named one
     */
    ToolAnswer daemon();
}

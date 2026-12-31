package eu.ciechanowiec.airness.maven.node.registry;

import eu.ciechanowiec.airness.maven.node.project.NodeInstallFiles;
import eu.ciechanowiec.airness.maven.node.project.NpmrcFile;
import eu.ciechanowiec.airness.maven.node.project.StaleHarnessRoutes;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * The line of a node project's {@code .npmrc} that routes the harness packages to the registry of this build.
 *
 * <p>Every other line of the file stays, since it may hold what pnpm needs, such as a registry token.
 *
 * @param npmrc the file
 * @param line  the line
 */
record HarnessRoute(Path npmrc, String line) {

    /**
     * Adds the line, in place of one a build that was killed could not remove.
     *
     * @param project the node project's directory
     * @param address the address of the registry
     * @return the route
     * @throws IOException when the file cannot be written
     */
    static HarnessRoute add(Path project, URI address) throws IOException {
        Path npmrc = project.resolve(NodeInstallFiles.NPMRC);
        StaleHarnessRoutes.onThisMachine().forget(npmrc);
        String line = StaleHarnessRoutes.line(address);
        List<String> kept = Files.exists(npmrc) ? Files.readAllLines(npmrc) : List.of();
        NpmrcFile.write(npmrc, Stream.concat(kept.stream(), Stream.of(line)).toList());
        return new HarnessRoute(npmrc, line);
    }

    /**
     * Removes the line, and the file with it when nothing else is left. A file that no longer holds the line stays as
     * it is.
     *
     * @throws IOException when the file cannot be written
     */
    void remove() throws IOException {
        List<String> lines = Files.exists(this.npmrc) ? Files.readAllLines(this.npmrc) : List.of();
        List<String> kept = lines.stream().filter(each -> !this.line.equals(each.strip())).toList();
        if (kept.size() < lines.size()) {
            NpmrcFile.write(this.npmrc, kept);
        }
    }
}

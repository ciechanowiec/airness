package eu.ciechanowiec.airness.maven.scanner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * What the OpenTofu module commands mount beside the staged input.
 *
 * @param providers the provider cache kept between runs
 * @param roots     a directory holding the host's trusted roots, for initialization behind an inspecting proxy
 * @param owner     the {@code uid:gid} the commands run as, or nothing where the file system has no owners
 */
record OpentofuWorkspace(Path providers, Path roots, Optional<String> owner) {

    private static final String UNIX_VIEW = "unix";

    /**
     * The user and group that own a directory the build created, as {@code uid:gid}. A container that runs as
     * this owner writes files the next clean can delete, even on a host whose daemon keeps container users, as
     * a rootful Linux daemon does. A file system without Unix owners, such as one on Windows, has no owner to
     * run as.
     *
     * @param directory the directory, which exists
     * @return the owner, or nothing where the file system keeps no Unix owners
     * @throws IOException when the owner cannot be read
     */
    static Optional<String> owner(Path directory) throws IOException {
        if (!directory.getFileSystem().supportedFileAttributeViews().contains(UNIX_VIEW)) {
            return Optional.empty();
        }
        return Optional.of(Files.getAttribute(directory, "unix:uid") + ":" + Files.getAttribute(directory, "unix:gid"));
    }
}

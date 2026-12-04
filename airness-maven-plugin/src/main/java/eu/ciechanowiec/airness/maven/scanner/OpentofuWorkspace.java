package eu.ciechanowiec.airness.maven.scanner;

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
}

package org.sample;

import java.nio.file.Path;

/**
 * A path the run is allowed to reach.
 *
 * @param value the permitted path
 */
public record SafePath(Path value) {
}

package org.sample;

import java.nio.file.Path;
import java.util.Optional;

/**
 * The project a run reads.
 */
public final class ProjectRepository {

    private final Path root;

    /**
     * Creates the repository.
     *
     * @param root where the project sits
     */
    public ProjectRepository(Path root) {
        this.root = root;
    }

    /**
     * Locates what a parsed request names.
     *
     * @param result what the request parsed to
     * @return the located path, empty when the name reaches nothing
     */
    public Optional<SafePath> locate(ParseResult result) {
        return result.name().isEmpty()
            ? Optional.empty()
            : Optional.of(new SafePath(this.root.resolve(result.name())));
    }
}

package org.sample;

import java.nio.file.Path;
import java.util.Map;

/**
 * Files the application keeps, found by the identifier it gave each.
 */
final class StorageTest {

    private final Path directory;
    private final Map<String, String> names;

    StorageTest(Path directory, Map<String, String> names) {
        this.directory = directory;
        this.names = Map.copyOf(names);
    }

    Path named(String name) {
        return this.directory.resolve(name);
    }

    String stored(String identifier) {
        return this.names.getOrDefault(identifier, "none");
    }
}

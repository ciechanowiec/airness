package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.image.DockerImages;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.scanner.HostDocker;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Docker as the images it holds and the digests each tag names, recording every image it listed.
 */
final class ListedImages implements HostDocker {

    private static final String SCANNER = "aquasec/trivy:0.76.2@sha256:" + "d".repeat(64);
    private static final String SAVE = "save";
    private static final String INSPECT = "inspect";

    private final Map<String, JsonNode> held;
    private final Map<String, String> tags;
    private final List<String> listed;

    ListedImages(Map<String, JsonNode> held, Map<String, String> tags) {
        this.held = held;
        this.tags = tags;
        this.listed = new ArrayList<>();
    }

    DockerImages images() {
        return new DockerImages(SCANNER, this);
    }

    List<String> listed() {
        return List.copyOf(this.listed);
    }

    @Override
    public String run(List<String> command, Optional<Path> input) {
        if (command.contains(SAVE)) {
            this.listed.add(command.getLast());
        }
        return input.map(_ -> ReportJson.encode(Objects.requireNonNull(this.held.get(this.listed.getLast()))))
            .orElseGet(() -> this.printed(command));
    }

    // What a command other than the scanner prints: the digest an inspected tag names, and nothing otherwise.
    private String printed(List<String> command) {
        if (!command.contains(INSPECT)) {
            return "";
        }
        String tagged = command.getLast();
        String pinned = Objects.requireNonNull(this.tags.get(tagged));
        return "[\"" + tagged.substring(0, tagged.indexOf(':')) + pinned.substring(pinned.indexOf('@')) + "\"]";
    }

    @Override
    public boolean succeeds(List<String> command) {
        return true;
    }
}

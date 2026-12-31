package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.report.ReportDestination;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * Stages the report and its SBOM before replacing earlier ones.
 *
 * @param root      repository root
 * @param directory ignored or external destination
 * @param names     the names of the two files
 */
record ReportPublication(Path root, Path directory, ReportNames names) {

    ReportPublication {
        directory = directory.toAbsolutePath().normalize();
    }

    @SneakyThrows
    void publish(String sbom, byte[] pdf) {
        List<String> written = List.of(this.names.sbom(), this.names.report());
        List<String> staging = written.stream().map(name -> name + ".tmp").toList();
        ReportDestination.verify(this.root, this.directory, Stream.concat(written.stream(), staging.stream()).toList());
        Files.createDirectories(this.directory);
        Path sbomStage = this.directory.resolve(staging.getFirst());
        Path pdfStage = this.directory.resolve(staging.getLast());
        try {
            Files.writeString(sbomStage, sbom);
            Files.write(pdfStage, pdf);
            this.replace(written);
            this.removeOlder(written);
        } finally {
            Files.deleteIfExists(sbomStage);
            Files.deleteIfExists(pdfStage);
        }
    }

    private void replace(List<String> written) throws IOException {
        Map<Path, byte[]> previous = written.stream().map(this.directory::resolve).filter(Files::isRegularFile)
            .collect(Collectors.toUnmodifiableMap(path -> path, ReportPublication::bytes));
        try {
            for (String name : written) {
                Files.move(
                    this.directory.resolve(name + ".tmp"), this.directory.resolve(name),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
                );
            }
        } catch (IOException exception) {
            this.restore(written, previous);
            throw exception;
        }
    }

    private void restore(List<String> written, Map<Path, byte[]> previous) throws IOException {
        for (String name : written) {
            Path file = this.directory.resolve(name);
            if (previous.containsKey(file)) {
                Files.write(file, Objects.requireNonNull(previous.get(file)));
            } else if (Files.isRegularFile(file)) {
                Files.delete(file);
            }
        }
    }

    @SneakyThrows
    private static byte[] bytes(Path file) {
        return Files.readAllBytes(file);
    }

    @SneakyThrows
    private void removeOlder(List<String> keep) {
        try (Stream<Path> files = Files.list(this.directory)) {
            for (Path file : files.filter(path -> this.old(path, keep)).toList()) {
                Files.delete(file);
            }
        }
    }

    private boolean old(Path file, List<String> keep) {
        String name = file.getFileName().toString();
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && this.names.earlier(name)
            && !keep.contains(name);
    }
}

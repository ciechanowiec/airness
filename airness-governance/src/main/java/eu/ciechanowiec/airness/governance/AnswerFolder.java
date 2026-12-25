package eu.ciechanowiec.airness.governance;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The folder {@link PublisherAnswers} keeps the last answer of each address in.
 *
 * <p>Each answer is a file of its own, named for its address by the address's readable part and its SHA-256, and it
 * holds the date it was given on and the address before the answer itself. An entry of another address or one that
 * cannot be read is no answer. An entry is written to a temporary file beside it and moved into place in one step, so
 * builds and modules that run side by side never read an entry half written.
 *
 * @param directory the folder
 */
record AnswerFolder(Path directory) {

    /**
     * How the address of the version metadata of an artifact ends.
     */
    static final String METADATA = "/maven-metadata.xml";

    private static final String LINE = "\n";
    private static final Pattern UNREADABLE = Pattern.compile("[^A-Za-z0-9._-]+");
    private static final int READABLE_LIMIT = 100;
    private static final int PARTS = 3;

    /**
     * The answer kept of an address.
     *
     * @param address the address
     * @return the answer, empty when the folder holds none that can be read
     */
    Optional<Kept> last(String address) {
        try {
            String[] parts = Files.readString(this.entry(address)).split(LINE, PARTS);
            return parts.length == PARTS && parts[1].equals(address)
                ? Optional.of(new Kept(LocalDate.parse(parts[0]), parts[2])) : Optional.empty();
        } catch (IOException | DateTimeParseException _) {
            // No entry, or one that cannot be read, is no answer, so only the publisher can give one.
            return Optional.empty();
        }
    }

    /**
     * Keeps an answer in place of the one before it.
     *
     * @param address the address that gave it
     * @param answer  the answer
     */
    void keep(String address, Kept answer) {
        Path entry = this.entry(address);
        try {
            Files.createDirectories(this.directory);
            // A name no other build picks, created with the permissions of any file the account writes, so the
            // container of a CI job and the runner that saves and restores the folder can both read the entry.
            Path temporary = this.directory.resolve("%s.%s.partial".formatted(entry.getFileName(), UUID.randomUUID()));
            replace(entry, temporary, String.join(LINE, answer.given().toString(), address, answer.text()));
        } catch (IOException _) {
            // An answer that cannot be kept is still the answer, so the build goes on and the next one asks again.
        }
    }

    // The entry changes in one step, from the old whole file to the new one, and the temporary file never stays.
    private static void replace(Path entry, Path temporary, String content) throws IOException {
        try {
            Files.writeString(temporary, content, StandardOpenOption.CREATE_NEW);
            Files.move(temporary, entry, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private Path entry(String address) {
        String path = Optional.ofNullable(URI.create(address).getPath()).orElse("");
        String named = path.endsWith(METADATA) ? path.substring(0, path.length() - METADATA.length()) : path;
        String directories = (named.startsWith("/") ? named.substring(1) : named).replace('/', '.');
        String readable = UNREADABLE.matcher(directories).replaceAll("_");
        String shortened = readable.length() > READABLE_LIMIT ? readable.substring(0, READABLE_LIMIT) : readable;
        return this.directory.resolve("%s-%s.txt".formatted(shortened, sha256(address)));
    }

    private static String sha256(String address) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    /**
     * An answer as it was kept.
     *
     * @param given the UTC date the publisher gave it on
     * @param text  the answer
     */
    record Kept(LocalDate given, String text) {
    }
}

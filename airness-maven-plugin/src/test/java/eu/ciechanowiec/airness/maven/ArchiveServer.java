package eu.ciechanowiec.airness.maven;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import lombok.SneakyThrows;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;

/**
 * A local HTTP server holding gzipped tar archives, which is where the pinned toolchain downloads from in a
 * test, and the archives themselves, written entry by entry.
 */
public final class ArchiveServer implements AutoCloseable {

    private static final int NOT_FOUND = 404;
    private static final int SUCCESS = 200;
    private static final long NO_BODY = -1;

    private final HttpServer server;
    private final Map<String, byte[]> archives;
    private final AtomicInteger requests;
    private final Map<String, Integer> statuses;
    private final List<Runnable> beforeAnswer;
    private final List<String> bodies;
    private final List<Optional<String>> credentials;

    @SneakyThrows
    public ArchiveServer() {
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.archives = new ConcurrentHashMap<>();
        this.requests = new AtomicInteger();
        this.statuses = new ConcurrentHashMap<>();
        this.beforeAnswer = new CopyOnWriteArrayList<>();
        this.bodies = new CopyOnWriteArrayList<>();
        this.credentials = new CopyOnWriteArrayList<>();
        this.server.createContext("/", this::answer);
        this.server.start();
    }

    public URI serve(String path, byte[] archive) {
        this.archives.put(path, archive.clone());
        return this.uri(path);
    }

    public void refuse(String path, int status) {
        this.statuses.put(path, status);
    }

    // Runs before every answer, which is where a test lets another build finish installing first.
    public void beforeAnswer(Runnable action) {
        this.beforeAnswer.add(action);
    }

    public URI uri(String path) {
        InetSocketAddress address = this.server.getAddress();
        return URI.create("http://" + address.getHostString() + ':' + address.getPort() + path);
    }

    public int requests() {
        return this.requests.get();
    }

    // The bodies of the requests answered so far, in the order they arrived.
    public List<String> bodies() {
        return List.copyOf(this.bodies);
    }

    // The Authorization header of every request answered so far, empty for a request that carried none.
    public List<Optional<String>> credentials() {
        return List.copyOf(this.credentials);
    }

    @Override
    public void close() {
        this.server.stop(0);
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static byte[] archive(List<Entry> entries) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new GZIPOutputStream(bytes))) {
            for (Entry entry : entries) {
                entry.writeTo(tar);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    /**
     * Packs entries into a zip, with the permission bits of each.
     *
     * @param entries the entries
     * @return the zip
     * @throws UncheckedIOException when the zip cannot be written
     */
    public static byte[] zip(List<Entry> entries) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes)) {
            for (Entry entry : entries) {
                entry.writeTo(zip);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    private void answer(HttpExchange exchange) throws IOException {
        this.requests.incrementAndGet();
        this.bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        this.credentials.add(Optional.ofNullable(exchange.getRequestHeaders().getFirst("Authorization")));
        this.beforeAnswer.forEach(Runnable::run);
        Optional<byte[]> body = Optional.ofNullable(this.archives.get(exchange.getRequestURI().getPath()));
        if (body.isEmpty()) {
            exchange.sendResponseHeaders(
                this.statuses.getOrDefault(exchange.getRequestURI().getPath(), NOT_FOUND), NO_BODY
            );
            exchange.close();
            return;
        }
        exchange.sendResponseHeaders(SUCCESS, body.get().length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body.get());
        }
    }

    /**
     * One archive entry.
     *
     * @param name    the entry name
     * @param flag    the tar type flag
     * @param mode    the permission bits
     * @param content the file content, empty for a directory
     */
    public record Entry(String name, byte flag, int mode, String content) {

        // rwxr-xr-x, written 0755 in octal.
        private static final int EXECUTABLE = 0x1ED;

        public static Entry directory(String name) {
            return new Entry(name, TarConstants.LF_DIR, EXECUTABLE, "");
        }

        public static Entry executable(String name, String content) {
            return new Entry(name, TarConstants.LF_NORMAL, EXECUTABLE, content);
        }

        void writeTo(TarArchiveOutputStream tar) throws IOException {
            byte[] bytes = this.content.getBytes(StandardCharsets.UTF_8);
            TarArchiveEntry entry = new TarArchiveEntry(this.name, this.flag);
            entry.setMode(this.mode);
            entry.setSize(bytes.length);
            tar.putArchiveEntry(entry);
            tar.write(bytes);
            tar.closeArchiveEntry();
        }

        void writeTo(ZipArchiveOutputStream zip) throws IOException {
            byte[] bytes = this.content.getBytes(StandardCharsets.UTF_8);
            ZipArchiveEntry entry = new ZipArchiveEntry(this.name);
            entry.setUnixMode((this.flag == TarConstants.LF_DIR ? UnixStat.DIR_FLAG : UnixStat.FILE_FLAG) | this.mode);
            zip.putArchiveEntry(entry);
            zip.write(bytes);
            zip.closeArchiveEntry();
        }
    }
}

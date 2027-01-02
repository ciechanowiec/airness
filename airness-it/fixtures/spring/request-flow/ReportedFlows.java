package org.sample;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

/**
 * Each marked line hands a request, or a defect no request is needed for, to the detector the marker names.
 */
@Controller
public final class ReportedFlows {

    private static final Logger LOG = LoggerFactory.getLogger(ReportedFlows.class);

    private final RestClient client;
    private final Path directory;
    private final StorageTest files;

    ReportedFlows(RestClient client, Path directory, StorageTest files) {
        this.client = client;
        this.directory = directory;
        this.files = files;
    }

    @GetMapping("/command")
    void command(@RequestParam(name = "value", required = true) String value) throws IOException {
        new ProcessBuilder("sh", "-c", value).start(); // COMMAND_INJECTION
    }

    @GetMapping("/listed-command")
    void listed(@RequestParam(name = "value", required = true) String value) throws IOException {
        new ProcessBuilder(List.of("sh", "-c", value)).start(); // COMMAND_INJECTION
        new ProcessBuilder(Stream.of("sh", "-c", value).toList()).start(); // COMMAND_INJECTION
    }

    @GetMapping("/path")
    String path(@RequestParam(name = "value", required = true) String value) throws IOException {
        return Files.readString(Path.of("/data", value)); // PATH_TRAVERSAL_IN
    }

    @GetMapping("/joined/{value}")
    String joined(@PathVariable("value") String value) throws IOException {
        return Files.readString(Path.of("/data/" + value.strip())); // PATH_TRAVERSAL_IN
    }

    @GetMapping("/optional")
    Path optional(@RequestParam("value") Optional<String> value) {
        return this.directory.resolve(value.orElseThrow()); // PATH_TRAVERSAL_IN
    }

    @PostMapping("/upload")
    Path upload(@RequestParam("file") MultipartFile file) {
        return this.directory.resolve(file.getOriginalFilename()); // PATH_TRAVERSAL_IN
    }

    @GetMapping("/elsewhere")
    Path elsewhere(@RequestParam(name = "value", required = true) String value) {
        return this.files.named(value); // PATH_TRAVERSAL_IN
    }

    @GetMapping("/stream")
    InputStream stream(@RequestParam(name = "value", required = true) String value) throws IOException {
        return new URL(value).openStream(); // URLCONNECTION_SSRF_FD
    }

    @GetMapping("/client")
    String client(@RequestParam(name = "value", required = true) String value) {
        return this.client.get().uri(value).retrieve().body(String.class); // URLCONNECTION_SSRF_FD
    }

    @GetMapping("/host")
    String host(@RequestParam(name = "value", required = true) String value) {
        return this.client.post().uri("https://" + value + "/{id}", 1).retrieve().body(String.class); // URLCONNECTION_SSRF_FD
    }

    @GetMapping("/jdk")
    HttpRequest jdk(@RequestParam(name = "value", required = true) String value) {
        return HttpRequest.newBuilder(URI.create("https://%s/x".formatted(value))).build(); // URLCONNECTION_SSRF_FD
    }

    @GetMapping("/redirect")
    void redirect(@RequestParam(name = "value", required = true) String value, HttpServletResponse response)
        throws IOException {
        response.sendRedirect(value); // UNVALIDATED_REDIRECT
    }

    @GetMapping("/statement")
    void statement(@RequestParam(name = "value", required = true) String value, JdbcTemplate database) {
        database.execute("delete from task where name = '" + value + "'"); // SQL_INJECTION_SPRING_JDBC
    }

    @GetMapping("/statement-query")
    void query(@RequestParam(name = "value", required = true) String value, JdbcClient database) {
        database.sql("delete from task where name = '" + value + "'").update(); // SQL_INJECTION
    }

    void servlet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Files.delete(this.directory.resolve(request.getParameter("value"))); // PATH_TRAVERSAL_IN
        response.sendRedirect(request.getHeader("Referer")); // UNVALIDATED_REDIRECT
    }

    void answered(HttpServletRequest request, HttpServletResponse response) throws IOException {
        LOG.warn("Refused {}", request.getHeader("Referer")); // CRLF_INJECTION_LOGS
        response.getWriter().write(request.getParameter("value")); // XSS_SERVLET
    }

    Object deserialize(HttpServletRequest request) throws IOException, ClassNotFoundException {
        return new ObjectInputStream(request.getInputStream()).readObject(); // OBJECT_DESERIALIZATION
    }

    Object parse(InputStream content) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(content); // XXE_DOCUMENT
    }

    byte[] digest(byte[] content) throws Exception {
        return MessageDigest.getInstance("MD5").digest(content); // WEAK_MESSAGE_DIGEST_MD5
    }
}

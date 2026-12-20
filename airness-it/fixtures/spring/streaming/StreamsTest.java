package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;

@ApplicationTest
class StreamsTest {

    @Test
    void receivesDirectStreamingBytes(@LocalServerPort int port) {
        HttpResponse<String> response = get(port, "/stream/direct");
        assertEquals(HttpStatus.OK.value(), response.statusCode());
        assertEquals("streamed", response.body());
    }

    @Test
    void receivesWrappedStreamingBytes(@LocalServerPort int port) {
        HttpResponse<String> response = get(port, "/stream/wrapped");
        assertEquals(HttpStatus.OK.value(), response.statusCode());
        assertEquals("streamed", response.body());
    }

    @Test
    void reachesTheFailureAdvice(@LocalServerPort int port) {
        HttpResponse<String> response = get(port, "/stream/failure");
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.statusCode());
        assertEquals("failed", response.body());
    }

    @SneakyThrows
    private static HttpResponse<String> get(int port, String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }
}

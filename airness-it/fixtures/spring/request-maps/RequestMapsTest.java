package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;

@ApplicationTest
class RequestMapsTest {

    @Test
    void collectsAllNamesAndTheFirstValue(@LocalServerPort int port) {
        HttpResponse<String> response = get(port, "/parameters?colour=blue&size=large&colour=green&empty=");
        assertEquals(HttpStatus.OK.value(), response.statusCode());
        assertEquals("colour=blue,empty=,size=large", response.body());
    }

    @Test
    void retainsRepeatedValuesWithoutSplittingCommas(@LocalServerPort int port) {
        HttpResponse<String> response = get(port, "/repeated?tag=red%2Cgreen&tag=blue&scope=all");
        assertEquals(HttpStatus.OK.value(), response.statusCode());
        assertEquals("scope=all,tag=red,green/blue", response.body());
    }

    @Test
    void acceptsEmptyMapsWithoutAnIndividualRequiredValue(@LocalServerPort int port) {
        assertEquals("", get(port, "/parameters").body());
        assertEquals("", get(port, "/repeated").body());
        HttpResponse<String> ignored = get(port, "/ignored");
        assertEquals(HttpStatus.OK.value(), ignored.statusCode());
        assertEquals("", ignored.body());
    }

    @Test
    void ignoresTheJavaVariableName(@LocalServerPort int port) {
        assertEquals(get(port, "/parameters?colour=blue").body(), get(port, "/ignored?colour=blue").body());
    }

    @Test
    void keepsNamedMapsOnTheNamedValuePath(@LocalServerPort int port) {
        assertEquals(HttpStatus.BAD_REQUEST.value(), get(port, "/named?colour=blue").statusCode());
        assertEquals("colour=blue", new Parameters().named(Map.of("colour", "blue")));
    }

    @Test
    void reachesTheFixtureFailureAdvice(@LocalServerPort int port) {
        HttpResponse<String> response = get(port, "/failure?message=fixture");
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

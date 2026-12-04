package com.example.starter;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;

/**
 * The letters the mail server of the suite took, read through its HTTP interface, and the switch that makes it
 * refuse every letter, so a test sees what the application does when a server does not take one.
 */
@UtilityClass
public final class Mailbox {

    private static final int ALWAYS = 100;

    private static final int NEVER = 0;

    /**
     * Answers every letter the server took, as its HTTP interface lists them: one JSON object per letter, which
     * names the sender, the recipients and the subject.
     *
     * @return that list, as JSON text
     */
    public static String letters() {
        return send(request("/api/v1/messages").GET().build());
    }

    /**
     * Removes every letter the server took, so a test reads only what it sent itself.
     */
    public static void empty() {
        send(request("/api/v1/messages").DELETE().build());
    }

    /**
     * Makes the server refuse every letter, until {@link #accept()} is called.
     */
    public static void refuse() {
        refusing(ALWAYS);
    }

    /**
     * Makes the server take every letter again.
     */
    public static void accept() {
        refusing(NEVER);
    }

    // Mailpit refuses each recipient with a temporary failure, as often as the probability says, in percent.
    private static void refusing(int probability) {
        String body = "{\"Recipient\":{\"ErrorCode\":451,\"Probability\":%d}}".formatted(probability);
        send(
            request("/api/v1/chaos")
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .PUT(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build()
        );
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(Containers.mailbox() + path));
    }

    @SneakyThrows
    private static String send(HttpRequest request) {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> answer = client.send(
                request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (HttpStatusCode.valueOf(answer.statusCode()).isError()) {
                throw new IllegalStateException(
                    "The mail server answered %d: %s".formatted(answer.statusCode(), answer.body())
                );
            }
            return answer.body();
        }
    }
}

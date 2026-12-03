package com.example.starter;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/**
 * The identity provider of the suite: the Keycloak {@link Containers} starts, holding the realm
 * {@code keycloak/realm.json} describes, which compose.yaml and the verification wrapper import too. The realm
 * is created through the admin API once the application of the suite listens, for its port, which the realm
 * sends a reader back to, and the tests make the people they sign in as through the same API, each under an
 * address nobody else uses. The application asks the provider for its configuration only at the first
 * sign-in, so it starts before the realm exists.
 *
 * <p>Nothing here judges anything: every method answers a value or changes the realm, and the tests assert.
 */
@UtilityClass
public final class Realm {

    /**
     * The image of the provider, which compose.yaml and the verification wrapper run too.
     */
    public static final String IMAGE = "quay.io/keycloak/keycloak:26.8.2";

    /**
     * The realm the people of the application live in.
     */
    public static final String NAME = "starter";

    /**
     * The client the application is registered as.
     */
    public static final String CLIENT = "web";

    /**
     * The port the provider answers at inside its container.
     */
    static final int PORT = 8080;

    /**
     * The administrator of the provider itself, who creates the realm and its people.
     */
    static final String ADMINISTRATOR = "bootstrap-admin";

    /**
     * The password of that administrator, drawn for the run.
     */
    static final String ADMINISTRATOR_SECRET = hex();

    /**
     * The secret the application's client authenticates with, drawn for the run.
     */
    static final String CLIENT_SECRET = hex();

    /**
     * The password every person of the realm file signs in with, drawn for the run.
     */
    static final String DEMO_SECRET = "Demo-" + hex();

    private static final Pattern ACCESS_TOKEN = Pattern.compile("\"access_token\":\"([^\"]+)\"");

    private static final Pattern IDENTIFIER = Pattern.compile("\"id\":\"([^\"]+)\"");

    // A refused call is answered with a status from 300 on, which the admin API answers no call it accepts with.
    private static final int REFUSED = 300;

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z_]+)}");

    /**
     * Answers the origin the provider is reached at, the same for the application and for a caller.
     *
     * @return that origin
     */
    public static String origin() {
        return "http://localhost:%d".formatted(Containers.KEYCLOAK.getMappedPort(PORT));
    }

    /**
     * Answers the issuer of the realm, which its tokens carry.
     *
     * @return the issuer
     */
    public static String issuer() {
        return "%s/realms/%s".formatted(origin(), NAME);
    }

    /**
     * Creates the realm for the application listening on the given port, which the realm sends a reader back
     * to, unless the realm exists already.
     *
     * @param port the port the application listens on
     */
    static void imported(int port) {
        boolean absent = !admin("GET", "", "").body().contains("\"realm\":\"%s\"".formatted(NAME));
        if (absent) {
            String origin = "http://localhost:%d".formatted(port);
            Map<String, String> values = Map.of(
                "APP_ORIGIN", origin, "OIDC_CLIENT_SECRET", CLIENT_SECRET, "DEMO_USER_PASSWORD", DEMO_SECRET
            );
            admin(
                "POST", "", PLACEHOLDER.matcher(read(Path.of("keycloak/realm.json"))).replaceAll(
                    placeholder -> Matcher.quoteReplacement(
                        values.getOrDefault(placeholder.group(1), placeholder.group())
                    )
                )
            );
        }
    }

    /**
     * Makes a person of the realm, enabled, with a verified address and the given roles of the application.
     *
     * @param email  the address, which is the name they sign in with too
     * @param name   the name the provider gives them, as a first and a last name
     * @param secret the password they sign in with
     * @param roles  the roles of the application's client they hold, possibly none
     * @return the identifier the provider gives them, which is the subject of their tokens
     */
    public static String person(String email, String name, String secret, String... roles) {
        String[] parts = name.split(" ", 2);
        String last = parts[parts.length - 1];
        HttpResponse<String> created = admin(
            "POST", "/%s/users".formatted(NAME), """
                {"username": "%s", "email": "%s", "firstName": "%s", "lastName": "%s", "enabled": true,
                 "emailVerified": true, "credentials": [{"type": "password", "value": "%s", "temporary": false}]}
                """.formatted(email, email, parts[0], last, secret)
        );
        String location = created.headers().firstValue(HttpHeaders.LOCATION).orElseThrow();
        String identifier = location.substring(location.lastIndexOf('/') + 1);
        for (String role : roles) {
            granted(identifier, role);
        }
        return identifier;
    }

    /**
     * Grants a person a role of the application's client.
     *
     * @param identifier the identifier the provider gives the person
     * @param role       the role
     */
    public static void granted(String identifier, String role) {
        admin("POST", mappings(identifier), "[%s]".formatted(role(role)));
    }

    /**
     * Withdraws a role of the application's client from a person.
     *
     * @param identifier the identifier the provider gives the person
     * @param role       the role
     */
    public static void withdrawn(String identifier, String role) {
        admin("DELETE", mappings(identifier), "[%s]".formatted(role(role)));
    }

    /**
     * Stops a person signing in, as an administrator of the provider does for somebody who has left.
     *
     * @param identifier the identifier the provider gives the person
     */
    public static void disabled(String identifier) {
        admin("PUT", "/%s/users/%s".formatted(NAME, identifier), "{\"enabled\": false}");
    }

    /**
     * Gives a person another address, as an administrator of the provider does.
     *
     * @param identifier the identifier the provider gives the person
     * @param email      the new address
     */
    public static void readdressed(String identifier, String email) {
        admin("PUT", "/%s/users/%s".formatted(NAME, identifier), "{\"email\": \"%s\"}".formatted(email));
    }

    private static String mappings(String identifier) {
        return "/%s/users/%s/role-mappings/clients/%s".formatted(NAME, identifier, client());
    }

    private static String role(String role) {
        return admin("GET", "/%s/clients/%s/roles/%s".formatted(NAME, client(), role), "").body();
    }

    private static String client() {
        Matcher found = IDENTIFIER.matcher(admin("GET", "/%s/clients?clientId=%s".formatted(NAME, CLIENT), "").body());
        if (!found.find()) {
            throw new IllegalStateException("The realm has no client %s".formatted(CLIENT));
        }
        return found.group(1);
    }

    @SneakyThrows
    private static HttpResponse<String> admin(String method, String path, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("%s/admin/realms%s".formatted(origin(), path)))
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token())
            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .method(
                method,
                body.isEmpty() ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)
            );
        HttpResponse<String> response = send(request.build());
        if (response.statusCode() >= REFUSED) {
            throw new IllegalStateException(
                "Keycloak refused %s %s: %d %s".formatted(method, path, response.statusCode(), response.body())
            );
        }
        return response;
    }

    private static String token() {
        String form = "grant_type=password&client_id=admin-cli&username=%s&password=%s".formatted(
            encoded(ADMINISTRATOR), encoded(ADMINISTRATOR_SECRET)
        );
        HttpResponse<String> answer = send(
            HttpRequest.newBuilder(URI.create("%s/realms/master/protocol/openid-connect/token".formatted(origin())))
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build()
        );
        Matcher token = ACCESS_TOKEN.matcher(answer.body());
        if (!token.find()) {
            throw new IllegalStateException("Keycloak refused its administrator: %d".formatted(answer.statusCode()));
        }
        return token.group(1);
    }

    @SneakyThrows
    private static HttpResponse<String> send(HttpRequest request) {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }

    @SneakyThrows
    private static String read(Path file) {
        return Files.readString(file);
    }

    // A UUID is drawn from a cryptographically strong generator, and its digits are what a secret needs here.
    private static String hex() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String encoded(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}

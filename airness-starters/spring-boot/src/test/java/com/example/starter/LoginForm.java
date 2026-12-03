package com.example.starter;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/**
 * A sign-in through the identity provider, driven over HTTP the way a browser drives it: the application sends
 * the caller on to the provider, the provider's sign-in form is posted with the person's credentials, and the
 * provider's answer is handed back to the application. Each sign-in begins a session of its own at the
 * provider, whose cookies are kept here for that sign-in alone.
 *
 * <p>The steps are offered apart, so a test can tamper with the answer, or hand it over without the session
 * that asked for it, before the application sees it.
 */
@UtilityClass
public final class LoginForm {

    /**
     * Where a sign-in begins at the application, which sends the caller on to the provider.
     */
    public static final String SIGN_IN = "/oauth2/authorization/app";

    // The sign-in form of the provider, whose address carries the state of the sign-in it belongs to.
    private static final Pattern FORM = Pattern.compile("<form[^>]*id=\"kc-form-login\"[^>]*action=\"([^\"]+)\"");

    /**
     * Begins a sign-in at the application and posts the provider's sign-in form, without handing the
     * provider's answer to the application yet.
     *
     * @param caller the caller signing in, whose cookies hold the sign-in the application began
     * @param email  the address the person signs in with at the provider
     * @param secret the password the person signs in with at the provider
     * @return the address the provider sends the browser back to, with the code and the state of the sign-in
     * @throws IllegalStateException when the provider answers without its sign-in form
     */
    public static URI answered(Caller caller, String email, String secret) {
        Map<String, String> cookies = new LinkedHashMap<>();
        URI authorization = URI.create(location(caller.get(SIGN_IN)));
        HttpResponse<String> page = provided(cookies, HttpRequest.newBuilder(authorization));
        Matcher form = FORM.matcher(page.body());
        if (!form.find()) {
            throw new IllegalStateException(
                "The provider answered %d at %s without its sign-in form: %s".formatted(
                    page.statusCode(), authorization, said(page.body())
                )
            );
        }
        String fields = "username=%s&password=%s&credentialId=".formatted(
            Caller.encoded(email), Caller.encoded(secret)
        );
        HttpResponse<String> posted = provided(
            cookies,
            HttpRequest.newBuilder(URI.create(form.group(1).replace("&amp;", "&")))
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(fields, StandardCharsets.UTF_8))
        );
        return URI.create(location(posted));
    }

    /**
     * Hands the provider's answer to the application, as the browser does once the provider sends it back.
     *
     * @param caller the caller signing in
     * @param answer the address the provider sends the browser back to
     * @return what the application answered, which says where it sends the reader
     */
    public static HttpResponse<String> delivered(Caller caller, URI answer) {
        return caller.get("%s?%s".formatted(answer.getRawPath(), answer.getRawQuery()));
    }

    /**
     * Answers where a response sends the caller.
     *
     * @param response what was answered
     * @return the address of its redirect
     * @throws IllegalStateException when the response is no redirect
     */
    public static String location(HttpResponse<?> response) {
        return response.headers()
            .firstValue(HttpHeaders.LOCATION)
            .orElseThrow(
                () -> new IllegalStateException("Expected a redirect, got %d".formatted(response.statusCode()))
            );
    }

    // The provider is asked with the cookies it set on this sign-in, which are kept here rather than in a
    // cookie store, because the provider marks some of them for HTTPS, which a store keeps from plain HTTP.
    @SneakyThrows
    private static HttpResponse<String> provided(Map<String, String> cookies, HttpRequest.Builder request) {
        String header = cookies.entrySet()
            .stream()
            .map(cookie -> "%s=%s".formatted(cookie.getKey(), cookie.getValue()))
            .collect(Collectors.joining("; "));
        if (!header.isEmpty()) {
            request.header(HttpHeaders.COOKIE, header);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(
                request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            response.headers().allValues(HttpHeaders.SET_COOKIE).forEach(cookie -> kept(cookies, cookie));
            return response;
        }
    }

    // What a page of the provider says, without its markup, which names why it refused.
    private static String said(String page) {
        return page.replaceAll("(?s)<(script|style)[^>]*>.*?</\\1>", " ")
            .replaceAll("<[^>]+>", " ")
            .replaceAll("\\s+", " ")
            .strip();
    }

    // A cookie a response set, kept under its name, replacing one of that name set before.
    private static void kept(Map<String, String> cookies, String cookie) {
        String pair = cookie.split(";", 2)[0];
        int separator = pair.indexOf('=');
        cookies.put(pair.substring(0, separator), pair.substring(separator + 1));
    }
}

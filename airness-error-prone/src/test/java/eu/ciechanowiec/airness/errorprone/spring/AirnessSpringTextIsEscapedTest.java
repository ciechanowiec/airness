package eu.ciechanowiec.airness.errorprone.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AirnessSpringTextIsEscapedTest {

    private static final String CHECK = AirnessSpringTextIsEscaped.class.getSimpleName();

    private static final String ANNOTATION = """
        package %s;

        import java.lang.annotation.Retention;
        import java.lang.annotation.RetentionPolicy;

        @Retention(RetentionPolicy.RUNTIME)
        public @interface %s {
            String[] value() default {};
            String[] path() default {};
            String[] produces() default {};
            String regexp() default "";
        }
        """;

    private static final String BINDING = "org.springframework.web.bind.annotation";

    private static final String MEDIA_TYPE = """
        package org.springframework.http;

        public class MediaType {
            public static final String TEXT_HTML_VALUE = "text/html";
            public static final String TEXT_PLAIN_VALUE = "text/plain";
            public static final MediaType TEXT_HTML = new MediaType();
            public static final MediaType TEXT_PLAIN = new MediaType();
            public static final MediaType TEXT_XML = new MediaType();
        }
        """;

    private static final String HEADERS = """
        package org.springframework.http;

        public class HttpHeaders {
            public static final String CONTENT_TYPE = "Content-Type";

            public void setContentType(MediaType type) {
            }
        }
        """;

    private static final String HTTP_ENTITY = """
        package org.springframework.http;

        public interface HttpEntity<T> {
        }
        """;

    private static final String RESPONSE_ENTITY = """
        package org.springframework.http;

        public class ResponseEntity<T> implements HttpEntity<T> {
            public ResponseEntity(T body, HttpHeaders headers, int status) {
            }

            public static <T> ResponseEntity<T> ok(T body) {
                return new ResponseEntity<>(body, null, 200);
            }

            public static BodyBuilder ok() {
                return null;
            }

            public interface BodyBuilder {
                BodyBuilder contentType(MediaType type);

                BodyBuilder header(String name, String... values);

                <T> ResponseEntity<T> body(T body);
            }
        }
        """;

    private static final String HTML_UTILS = """
        package org.springframework.web.util;

        public final class HtmlUtils {
            public static String htmlEscape(String text) {
                return text;
            }
        }
        """;

    private static final String PAGES = """
        package example;

        import jakarta.validation.constraints.*;
        import java.util.*;
        import java.util.function.*;
        import org.springframework.http.*;
        import org.springframework.web.bind.annotation.*;
        import org.springframework.web.util.HtmlUtils;

        %s
        class Pages {

            static final Set<String> THEMES = Set.of("dark", "light");

            enum Status { OPEN, CLOSED; String label() { return name(); } }

            record Found<T>(T query) { }

            %s
            public %s search(%s) {
                %s
            }
        }
        """;

    private static final String REST = "@RestController";
    private static final String GET = "@GetMapping(\"/search\")";
    private static final String TEXT = "String";
    private static final String QUERY = "@RequestParam(\"q\") String query";
    private static final String ECHO = "return \"<h1>Results for \" + query + \"</h1>\";";

    @TempDir
    private Path directory;

    @ParameterizedTest
    @ValueSource(
        strings = {
            ECHO,
            "return query;",
            "return query + \" was not found\";",
            "return \"Hello \".concat(query);",
            "return \"<b>%s</b>\".formatted(query.strip().toLowerCase());",
            "return String.format(\"<b>%s</b> of %d\", query, 1);",
            "return String.join(\" \", \"Hello\", query);",
            "return new StringBuilder(\"<b>\").append(query).append(\"</b>\").toString();",
            "return (query.isEmpty() ? \"nothing\" : query);",
            "return Objects.requireNonNullElse(query, \"nothing\");",
            "if (query.isBlank()) { return \"nothing\"; } return \"Hello \" + query;",
            "List<String> names = new ArrayList<>(); names.add(\"a\"); return query;",
            "Map<String, String> seen = new HashMap<>(); seen.put(\"a\", \"b\"); return query;",
            "String page = \"<h1>\" + query + \"</h1>\"; return page;",
            "String page = \"\"\"\n            <h1>%s</h1>\n            \"\"\".formatted(query); return page;"
        }
    )
    void reportsAValueAnsweredAsItWasSent(String body) {
        assertEquals(1, this.findings(REST, GET, QUERY, body));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "return HtmlUtils.htmlEscape(query);",
            "return \"<h1>\" + HtmlUtils.htmlEscape(\"Results for \" + query) + \"</h1>\";",
            "return query.trim().isEmpty() ? \"nothing\" : \"something\";",
            "return \"Length \" + query.trim().length();",
            "return \"Left \" + (10 - query.length());",
            "class Later { String text() { return query; } } return \"Sent \" + new Later().hashCode();",
            "return \"Tag \" + query.toLowerCase().replaceAll(\"[^a-z]\", \"\");",
            "return Status.valueOf(query).label();",
            "return \"Order \" + Long.valueOf(query);",
            "return \"Order \" + Long.parseLong(query);",
            "if (!THEMES.contains(query)) { return \"unknown\"; } return \"Theme \" + query;",
            "return query.matches(\"[a-z]+\") ? query : \"unknown\";",
            "String order = \"<order>\" + query + \"</order>\"; System.out.println(order); return \"Sent\";",
            "Supplier<String> later = () -> { return query; }; return \"Sent \" + later.hashCode();",
            "String query2 = query; query2 = HtmlUtils.htmlEscape(query2); return query2;"
        }
    )
    void passesOverAValueThatIsNotAnsweredAsItWasSent(String body) {
        assertEquals(0, this.findings(REST, GET, QUERY, body));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "@PathVariable(\"name\") String query",
            "@RequestBody String query",
            "@RequestHeader(\"User-Agent\") String query",
            "@CookieValue(\"last\") String query",
            "String query"
        }
    )
    void readsEveryParameterTheCallerFills(String parameter) {
        assertEquals(1, this.findings(REST, GET, parameter, ECHO));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "@RequestParam(\"q\") int query",
            "@RequestParam(\"q\") UUID query",
            "@RequestParam(\"q\") Status query",
            "@RequestAttribute(\"trace\") String query",
            "@PathVariable(\"name\") @Pattern(regexp = \"[a-z]+\") String query"
        }
    )
    void passesOverAParameterThatHoldsNoMarkupOfTheCaller(String parameter) {
        assertEquals(0, this.findings(REST, GET, parameter, ECHO));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "return ResponseEntity.ok(\"<p>\" + query);",
            "return ResponseEntity.ok().body(query);",
            "return new ResponseEntity<>(\"Hello \" + query, null, 200);",
            "return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(query);",
            "return ResponseEntity.ok().contentType(MediaType.TEXT_XML).body(\"<r>\" + query + \"</r>\");",
            "return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, \"text/html\").body(query);",
            "return ResponseEntity.ok().header(\"X-Kind\", \"text/plain\").body(query);"
        }
    )
    void readsTheBodyOfAResponseEntity(String body) {
        assertEquals(1, this.findings(PAGES.formatted("@Controller", GET, "ResponseEntity<?>", QUERY, body)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "return ResponseEntity.ok(new Found<>(query));",
            "return ResponseEntity.ok(Map.of(\"q\", query));",
            "return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(\"No HTML page named \" + query);",
            "return ResponseEntity.ok().header(\"content-type\", \"text/plain\").body(query);",
            "HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.TEXT_PLAIN);"
                + " return new ResponseEntity<>(\"Hello \" + query, headers, 200);"
        }
    )
    void passesOverABodyThatIsNoPage(String body) {
        assertEquals(0, this.findings(PAGES.formatted("@Controller", GET, "ResponseEntity<?>", QUERY, body)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "@GetMapping(path = \"/search\", produces = MediaType.TEXT_HTML_VALUE)",
            "@RequestMapping(produces = \"text/html;charset=UTF-8\")",
            "@PostMapping(produces = {MediaType.TEXT_PLAIN_VALUE, \"image/svg+xml\"})",
            "@GetMapping(produces = \"application/xml\")",
            "@PutMapping", "@PatchMapping", "@DeleteMapping"
        }
    )
    void readsAMappingThatAnswersWithAPage(String mapping) {
        assertEquals(1, this.findings(REST, mapping, QUERY, ECHO));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "@GetMapping(path = \"/search.html\", produces = MediaType.TEXT_PLAIN_VALUE)",
            "@GetMapping(produces = \"application/json\")",
            "@GetMapping(produces = \"application/rss+xml\")",
            "@ResponseBody"
        }
    )
    void passesOverAMappingThatAnswersWithSomethingElseAndAMethodWithoutOne(String mapping) {
        assertEquals(0, this.findings(REST, mapping, QUERY, ECHO));
    }

    @Test
    void readsTheMediaTypeOfTheClassUnlessTheMethodDeclaresItsOwn() {
        String plain = "@RestController @RequestMapping(path = \"/a\", produces = \"text/plain\")";
        assertEquals(0, this.findings(plain, GET, QUERY, ECHO));
        assertEquals(1, this.findings(plain, "@GetMapping(produces = \"text/html\")", QUERY, ECHO));
    }

    @Test
    void readsAnAnswerThatIsTheBodyAndNoViewName() {
        assertEquals(0, this.findings("@Controller", GET, QUERY, ECHO));
        assertEquals(1, this.findings("@Controller", "@ResponseBody " + GET, QUERY, ECHO));
        assertEquals(1, this.findings("@ResponseBody", GET, QUERY, ECHO));
    }

    @Test
    void readsProductionSourcesAlone() {
        String source = PAGES.formatted(REST, GET, TEXT, QUERY, ECHO);
        assertEquals(List.of(), ErrorProneRule.findingsIn(this.directory, CHECK, "test", with(source)));
    }

    // How often the check reports a handler that returns a String.
    private int findings(String type, String mapping, String parameter, String body) {
        return this.findings(PAGES.formatted(type, mapping, TEXT, parameter, body));
    }

    private int findings(String source) {
        return ErrorProneRule.findings(this.directory, CHECK, with(source)).size();
    }

    private static String[] with(String source) {
        return Stream.concat(
            Stream.of(source, MEDIA_TYPE, HEADERS, HTTP_ENTITY, RESPONSE_ENTITY, HTML_UTILS),
            Stream.concat(
                Stream.of(
                    "RestController", "ResponseBody", "RequestMapping", "GetMapping", "PostMapping", "PutMapping",
                    "PatchMapping", "DeleteMapping", "RequestParam", "PathVariable", "RequestBody", "RequestHeader",
                    "CookieValue", "RequestAttribute", "Controller"
                ).map(name -> ANNOTATION.formatted(BINDING, name)),
                Stream.of(ANNOTATION.formatted("jakarta.validation.constraints", "Pattern"))
            )
        ).toArray(String[]::new);
    }
}

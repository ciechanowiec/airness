package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpringSecurityCsrfCheckstyleTest {

    private static final String RULE = "AirnessSpringSecurityCsrfIsNotDisabled";

    private static final List<String> OFF = List.of(
        "http.csrf(AbstractHttpConfigurer::disable);", "http.csrf(CsrfConfigurer::disable);",
        "http.csrf( AbstractHttpConfigurer :: disable );",
        "http.csrf(org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer::disable);",
        "http.csrf(csrf -> csrf.disable());", "http.csrf((csrf) -> csrf.disable());",
        "http.csrf((CsrfConfigurer<HttpSecurity> csrf) -> csrf.disable());",
        "http.csrf(csrf -> { csrf.disable(); });",
        "http.csrf(csrf -> { log.info(\"off\");\n csrf.disable(); });",
        "http.csrf(csrf -> { if (local) { csrf.disable(); } });", "http.csrf().disable();",
        "http\n            .csrf(\n                AbstractHttpConfigurer::disable\n            );"
    );

    private static final List<String> SCOPED = List.of(
        "http.csrf(csrf -> csrf.ignoringRequestMatchers(\"/hooks/**\"));", "http.csrf(Customizer.withDefaults());",
        "http.csrf(csrf -> csrf.spa());",
        "http.csrf(csrf -> { csrf.spa(); }).httpBasic(basic -> { basic.disable(); });",
        "http.httpBasic(AbstractHttpConfigurer::disable);",
        "http.csrf(Customizer.withDefaults()).httpBasic(AbstractHttpConfigurer::disable);",
        "// http.csrf(AbstractHttpConfigurer::disable);"
    );

    @Test
    void reportsProtectionTurnedOffForTheWholeChain(@TempDir Path directory) {
        assertEquals(OFF, OFF.stream().filter(statement -> reported(directory, statement)).toList());
    }

    @Test
    void acceptsProtectionThatIsScopedOrLeftOn(@TempDir Path directory) {
        assertEquals(List.of(), SCOPED.stream().filter(statement -> reported(directory, statement)).toList());
    }

    private static boolean reported(Path directory, String statement) {
        return CheckstyleRule.findings(directory, chain(statement), RULE) > 0;
    }

    private static String chain(String statement) {
        return """
            class Sample {
                void chain(HttpSecurity http) {
                    %s
                }
            }
            """.formatted(statement);
    }
}

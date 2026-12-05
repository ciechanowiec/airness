package eu.ciechanowiec.airness.errorprone.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessSpringSignInIsDelegatedTest {

    private static final String CHECK = AirnessSpringSignInIsDelegated.class.getSimpleName();

    private static final String PRODUCTION = "main";

    private static final List<String> LIBRARY = List.of(
        """
            package org.springframework.context.annotation;

            public @interface Bean {
            }
            """,
        """
            package org.springframework.security.core.userdetails;

            public interface UserDetailsService {
                Object loadUserByUsername(String name);
            }
            """,
        """
            package org.springframework.security.core.userdetails;

            public class User {
            }
            """,
        """
            package org.springframework.security.provisioning;

            import org.springframework.security.core.userdetails.UserDetailsService;

            public interface UserDetailsManager extends UserDetailsService {
            }
            """,
        """
            package org.springframework.security.provisioning;

            public class InMemoryUserDetailsManager implements UserDetailsManager {
                @Override
                public Object loadUserByUsername(String name) {
                    return name;
                }
            }
            """,
        """
            package org.springframework.security.provisioning;

            public class JdbcUserDetailsManager implements UserDetailsManager {
                @Override
                public Object loadUserByUsername(String name) {
                    return name;
                }
            }
            """,
        """
            package org.springframework.security.crypto.password;

            public interface PasswordEncoder {
                String encode(CharSequence raw);
            }
            """,
        """
            package org.springframework.security.crypto.bcrypt;

            import org.springframework.security.crypto.password.PasswordEncoder;

            public class BCryptPasswordEncoder implements PasswordEncoder {
                public BCryptPasswordEncoder(int strength) {
                }

                @Override
                public String encode(CharSequence raw) {
                    return raw.toString();
                }
            }
            """,
        """
            package org.springframework.security.crypto.factory;

            import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
            import org.springframework.security.crypto.password.PasswordEncoder;

            public final class PasswordEncoderFactories {
                public static PasswordEncoder createDelegatingPasswordEncoder() {
                    return new BCryptPasswordEncoder(10);
                }
            }
            """,
        """
            package org.springframework.security.authentication.dao;

            import org.springframework.security.crypto.password.PasswordEncoder;

            public class DaoAuthenticationProvider {
                public DaoAuthenticationProvider(PasswordEncoder encoder) {
                }
            }
            """,
        """
            package org.springframework.security.config;

            public interface Customizer {
                void customize(Object configurer);
            }
            """,
        """
            package org.springframework.security.config.annotation.web.builders;

            import org.springframework.security.config.Customizer;
            import org.springframework.security.core.userdetails.UserDetailsService;

            public final class HttpSecurity {
                public HttpSecurity formLogin() {
                    return this;
                }

                public HttpSecurity formLogin(Customizer customizer) {
                    return this;
                }

                public HttpSecurity httpBasic() {
                    return this;
                }

                public HttpSecurity httpBasic(Customizer customizer) {
                    return this;
                }

                public HttpSecurity oauth2Login(Customizer customizer) {
                    return this;
                }

                public HttpSecurity userDetailsService(UserDetailsService service) {
                    return this;
                }
            }
            """,
        """
            package example.lookalike;

            public interface PasswordEncoder {
                String encode(CharSequence raw);
            }
            """
    );

    private static final String HASHING = """
        package example;

        import java.util.function.Function;
        import org.springframework.security.crypto.factory.PasswordEncoderFactories;
        import org.springframework.security.crypto.password.PasswordEncoder;

        class Hashing {
            String hash(PasswordEncoder encoder) { /* reported */
                return encoder.encode("typed"); /* reported */
            }

            Object made() {
                return PasswordEncoderFactories.createDelegatingPasswordEncoder(); /* reported */
            }

            Function<CharSequence, String> hashing(PasswordEncoder encoder) { /* reported */
                return encoder::encode; /* reported */
            }

            String inferred() {
                var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder(); /* reported */ /* reported */
                return encoder.encode("typed"); /* reported */
            }
        }
        """;

    @Test
    void reportsEachNativeSignInTypeWhereverItIsReferenced(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;
            import org.springframework.context.annotation.Bean;
            import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
            import org.springframework.security.core.userdetails.UserDetailsService;
            import org.springframework.security.crypto.password.PasswordEncoder;
            import org.springframework.security.provisioning.InMemoryUserDetailsManager;
            import org.springframework.security.provisioning.JdbcUserDetailsManager;
            import org.springframework.security.provisioning.UserDetailsManager;

            class Accounts {
                private final PasswordEncoder encoder; /* reported */

                Accounts(PasswordEncoder encoder) { /* reported */
                    this.encoder = encoder;
                }

                @Bean
                UserDetailsService users(UserDetailsManager manager) { /* reported */ /* reported */
                    return manager;
                }

                @Bean
                InMemoryUserDetailsManager memory() { /* reported */
                    return new InMemoryUserDetailsManager(); /* reported */
                }

                JdbcUserDetailsManager stored(List<JdbcUserDetailsManager> managers) { /* reported */ /* reported */
                    return managers.getFirst(); /* reported */
                }

                Object provider() {
                    DaoAuthenticationProvider made; /* reported */
                    made = new DaoAuthenticationProvider(this.encoder); /* reported */
                    return made;
                }

                Class<?> named() {
                    return org.springframework.security.crypto.password.PasswordEncoder.class; /* reported */
                }
            }

            interface Directory extends UserDetailsService { /* reported */
            }
            """;
        assertEquals(ErrorProneRule.marked(source), findings(directory, PRODUCTION, source));
    }

    @Test
    void reportsACallOnAValueOfANativeTypeAndACallHandingOneOut(@TempDir Path directory) {
        assertEquals(ErrorProneRule.marked(HASHING), findings(directory, PRODUCTION, HASHING));
    }

    @Test
    void reportsFormLoginAndHttpBasicCalledOrReferenced(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.function.BiFunction;
            import java.util.function.Function;
            import org.springframework.security.config.Customizer;
            import org.springframework.security.config.annotation.web.builders.HttpSecurity;

            class Chains {
                HttpSecurity configured(HttpSecurity http) {
                    return http.formLogin(form -> { }).httpBasic(basic -> { }); /* reported */ /* reported */
                }

                HttpSecurity defaults(HttpSecurity http) {
                    return http.formLogin().httpBasic(); /* reported */ /* reported */
                }

                Function<Customizer, HttpSecurity> form(HttpSecurity http) {
                    return http::formLogin; /* reported */
                }

                BiFunction<HttpSecurity, Customizer, HttpSecurity> basic() {
                    return HttpSecurity::httpBasic; /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), findings(directory, PRODUCTION, source));
    }

    @Test
    void reportsALambdaOrAMethodReferenceImplementingAUserDetailsService(@TempDir Path directory) {
        String source = """
            package example;

            import org.springframework.security.config.annotation.web.builders.HttpSecurity;

            class Lookups {
                HttpSecurity lambda(HttpSecurity http) {
                    return http.userDetailsService(name -> name); /* reported */
                }

                HttpSecurity referenced(HttpSecurity http) {
                    return http.userDetailsService(this::find); /* reported */
                }

                Object find(String name) {
                    return name;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), findings(directory, PRODUCTION, source));
    }

    @Test
    void reportsASubtypeOfANativeSignInType(@TempDir Path directory) {
        String source = """
            package example;

            import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
            import org.springframework.security.provisioning.UserDetailsManager;

            class Strength {
                Object strong() {
                    return new BCryptPasswordEncoder(12); /* reported */
                }

                Object own(Users users) { /* reported */
                    return users;
                }
            }

            interface Users extends UserDetailsManager { /* reported */
            }
            """;
        assertEquals(ErrorProneRule.marked(source), findings(directory, PRODUCTION, source));
    }

    @Test
    void acceptsOpenIdConnectAndTypesThatOnlyShareAName(@TempDir Path directory) {
        String source = """
            package example;

            import example.lookalike.PasswordEncoder;
            import org.springframework.security.config.annotation.web.builders.HttpSecurity;
            import org.springframework.security.core.userdetails.User;

            class Federated {
                HttpSecurity chain(HttpSecurity http) {
                    return http.oauth2Login(login -> { });
                }

                String hashed(PasswordEncoder encoder) {
                    return encoder.encode("typed");
                }

                Object person() {
                    return new User();
                }
            }
            """;
        assertEquals(List.of(), findings(directory, PRODUCTION, source));
    }

    @Test
    void passesOverTestSources(@TempDir Path directory) {
        assertEquals(List.of(), findings(directory, "test", HASHING));
    }

    @Test
    void refusesASuppression(@TempDir Path directory) {
        String source = """
            package example;

            import org.springframework.security.crypto.password.PasswordEncoder;

            class Kept {
                @SuppressWarnings("AirnessSpringSignInIsDelegated")
                private final PasswordEncoder encoder = null;
            }
            """;
        assertEquals(List.of(7L), findings(directory, PRODUCTION, source));
    }

    private static List<Long> findings(Path directory, String scope, String source) {
        return ErrorProneRule.findingsInFirst(
            directory, CHECK, scope, Stream.concat(Stream.of(source), LIBRARY.stream()).toArray(String[]::new)
        );
    }
}

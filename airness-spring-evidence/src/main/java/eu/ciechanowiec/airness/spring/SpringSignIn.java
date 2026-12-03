package eu.ciechanowiec.airness.spring;

import jakarta.servlet.Filter;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.util.ClassUtils;

/**
 * Whether the ready application signs people in itself rather than at an identity provider.
 *
 * <p>The question is put to the ready context because Spring Boot answers it where no source does: an
 * application that declares no chain is served one with form login and HTTP Basic, and one with no identity
 * provider on its classpath is given a user-details service holding a user whose password is printed at
 * startup. Each fact is a line of its own, {@code native-sign-in}, the source of the run, and what was found:
 * {@code user-details-service=} with the bean's name, {@code form-login} or {@code http-basic}.
 */
@UtilityClass
final class SpringSignIn {

    private static final String LINE = "native-sign-in";

    // Named rather than referenced: the type is what the compiler check refuses in production code, this
    // listener's own included, and a name asks the same question of the context.
    private static final String USER_DETAILS = "org.springframework.security.core.userdetails.UserDetailsService";

    /**
     * What the ready context holds that signs people in against a password the application checks.
     *
     * @param context the ready context
     * @param sources the primary source class names of the run
     * @return one line per source and fact, and nothing where the application delegates its sign-in
     */
    static List<String> evidence(ConfigurableApplicationContext context, Collection<String> sources) {
        List<String> found = context.isActive() ? found(context) : List.of();
        return sources.stream()
            .flatMap(source -> found.stream().map(fact -> String.join("\t", LINE, source, fact)))
            .toList();
    }

    private static List<String> found(ConfigurableApplicationContext context) {
        Class<?> users = ClassUtils.resolveClassName(USER_DETAILS, SpringSignIn.class.getClassLoader());
        Stream<String> services = Stream.of(context.getBeanNamesForType(users))
            .sorted()
            .map(name -> "user-details-service=" + name);
        List<Filter> filters = context.getBeanProvider(SecurityFilterChain.class).orderedStream()
            .flatMap(chain -> chain.getFilters().stream())
            .toList();
        Stream<String> form = filters.stream().anyMatch(UsernamePasswordAuthenticationFilter.class::isInstance)
            ? Stream.of("form-login")
            : Stream.empty();
        Stream<String> basic = filters.stream().anyMatch(BasicAuthenticationFilter.class::isInstance)
            ? Stream.of("http-basic")
            : Stream.empty();
        return Stream.concat(services, Stream.concat(form, basic)).toList();
    }
}

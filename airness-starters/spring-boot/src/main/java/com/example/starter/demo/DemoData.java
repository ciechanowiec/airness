package com.example.starter.demo;

import com.example.starter.identity.Registrations;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.stereotype.Component;

/**
 * Writes the people and tasks of {@link DemoCast} when the application is asked to, so a local run opens
 * on a team in the middle of its work rather than on empty lists.
 *
 * <p>It is off unless {@code app.demo-data} is true, which a deployment never sets. It runs first among the
 * runners, and writes nothing once any of its people has an account, so a restart neither repeats it nor
 * touches an application whose data is its own.
 *
 * <p>Everything goes through the application layer. The accounts are written before anybody has signed in,
 * and each is bound to its person at their first sign-in through the identity provider, whose realm gives
 * them the same addresses. Each person then writes their own tasks, signed in the way the provider would have
 * signed them in, so every task has the owner the pages would have given it.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class DemoData implements ApplicationRunner {

    private static final String WRITTEN = "Demonstration data was written: {} people and {} tasks";

    private final DemoLayer layer;

    private final boolean wanted;

    /**
     * Writes the demonstration data through the given application layer.
     *
     * @param layer  the application layer the data is written through
     * @param wanted whether the application is asked for demonstration data
     */
    public DemoData(DemoLayer layer, @Value("${app.demo-data}") boolean wanted) {
        this.layer = layer;
        this.wanted = wanted;
    }

    /**
     * Writes the demonstration data if it is asked for and not yet written, and does nothing otherwise.
     *
     * @param arguments what the command line passed to the container
     */
    @Override
    public void run(ApplicationArguments arguments) {
        if (this.wanted && DemoCast.PEOPLE.stream().noneMatch(person -> this.layer.known(person.email()))) {
            this.write();
        }
    }

    private void write() {
        LocalDate today = this.layer.today();
        DemoCast.PEOPLE.forEach(this.layer::admit);
        DemoCast.PEOPLE.forEach(person -> acting(person, () -> this.seeded(person, today)));
        int written = DemoCast.PEOPLE.stream().mapToInt(person -> person.tasks().size()).sum();
        log.atInfo().log(WRITTEN, DemoCast.PEOPLE.size(), written);
    }

    // Each person is given the portrait the demonstration ships for them, and each of their tasks the picture
    // shipped for it, named by the person and the task's place among theirs, counted from one.
    private void seeded(DemoPerson person, LocalDate today) {
        this.layer.portray("demo/people/%s.webp".formatted(person.slug()));
        IntStream.range(0, person.tasks().size()).forEach(
            index -> this.layer.attach(
                this.layer.create(person.tasks().get(index).content(today)),
                "demo/tasks/%s-%d.webp".formatted(person.slug(), index + 1)
            )
        );
    }

    // The services judge the reader the security context names, so the work runs with the person signed in
    // as the identity provider signs them in, named by their address and holding their role, and the context
    // is emptied afterwards, so nothing later on this thread acts as them.
    private static void acting(DemoPerson person, Runnable work) {
        DefaultOAuth2User signedIn = new DefaultOAuth2User(
            List.of(person.role()), Map.of(StandardClaimNames.EMAIL, person.email()), StandardClaimNames.EMAIL
        );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
            new OAuth2AuthenticationToken(signedIn, List.of(person.role()), Registrations.ID)
        );
        SecurityContextHolder.setContext(context);
        try {
            work.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}

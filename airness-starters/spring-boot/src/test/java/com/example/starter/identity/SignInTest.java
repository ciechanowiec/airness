package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.Caller;
import com.example.starter.DatabaseTest;
import com.example.starter.LoginForm;
import com.example.starter.Realm;
import com.example.starter.audit.AuditAction;
import com.example.starter.audit.AuditTrail;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.web.util.UriComponentsBuilder;

// Signing in through the identity provider, and the session it opens, against the suite's own Keycloak.
@DatabaseTest
class SignInTest {

    private static final String REFUSED = "/login?failed=true";

    private static final String ENDED = "/login?ended=true";

    // The roles of the application's client at the provider, as the realm names them.
    private static final String USER = "user";

    private static final String ADMIN = "admin";

    private static final String RECORDED = """
        SELECT COUNT(*) FROM audit_event WHERE action = ? AND target = ? AND actor = ?""";

    private final SignIns signIns;

    private final UserRepository repository;

    private final JdbcTemplate database;

    private final StoredSessions sessions;

    SignInTest(
        SignIns signIns,
        UserRepository repository,
        JdbcTemplate database,
        FindByIndexNameSessionRepository<? extends Session> sessions
    ) {
        this.signIns = signIns;
        this.repository = repository;
        this.database = database;
        this.sessions = new StoredSessions(sessions);
    }

    private static String landing(HttpResponse<String> response) {
        return response.headers().firstValue(HttpHeaders.LOCATION).orElse("");
    }

    // A person of the realm of the test's own, holding the given roles, who has not signed in yet.
    private static Person person(String who, String... roles) {
        String email = Accounts.fresh(who);
        return new Person(email, Realm.person(email, "Spec %s".formatted(who), Accounts.SECRET, roles));
    }

    // The provider grants the person the administrator's role and gives them another address.
    private static void promotedAndMoved(Person person, String moved) {
        Realm.granted(person.subject(), ADMIN);
        Realm.readdressed(person.subject(), moved);
    }

    private Optional<User> account(String email) {
        return this.repository.findByProfileEmail(email);
    }

    private long recorded(AuditAction action, String target, String actor) {
        return Objects.requireNonNull(
            this.database.queryForObject(RECORDED, Long.class, action.name(), target, actor)
        );
    }

    @Test
    void createsTheAccountTheProviderDescribesAndRecordsTheSignIn(@LocalServerPort int port) {
        Person person = person("created", USER);
        HttpResponse<String> answer = new Caller(port).signIn(person.email(), Accounts.SECRET);
        User account = this.account(person.email()).orElseThrow();
        String reference = account.getReference().toString();
        assertAll(
            () -> assertTrue(landing(answer).endsWith("/"), landing(answer)),
            () -> assertEquals(person.subject(), account.getSubject()),
            () -> assertEquals("Spec created", account.getProfile().fullName()),
            () -> assertEquals(Role.USER, account.getRole()),
            () -> assertEquals(1, this.recorded(AuditAction.ACCOUNT_CREATED, reference, AuditTrail.PROVIDER)),
            () -> assertEquals(1, this.recorded(AuditAction.SIGN_IN, reference, reference))
        );
    }

    @Test
    void bindsTheAccountWrittenForThePersonBeforeTheirFirstSignIn(@LocalServerPort int port) {
        Person person = person("bound", ADMIN);
        User written = this.signIns.awaiting(new UserProfile(person.email(), "Spec bound"), Role.USER);
        Caller.signedIn(port, person.email(), Accounts.SECRET);
        User bound = this.account(person.email()).orElseThrow();
        assertAll(
            () -> assertEquals(written.getReference(), bound.getReference()),
            () -> assertEquals(person.subject(), bound.getSubject()),
            () -> assertEquals(Role.ADMIN, bound.getRole())
        );
    }

    @Test
    void sendsAReaderSignedInAlreadyHomeFromTheSignInPage(@LocalServerPort int port) {
        Person person = person("returning", USER);
        Caller caller = Caller.signedIn(port, person.email(), Accounts.SECRET);
        assertTrue(landing(caller.get("/login")).endsWith("/"));
    }

    @Test
    void refusesAPersonTheProviderGrantsNoRoleOfTheApplication(@LocalServerPort int port) {
        Person person = person("roleless");
        HttpResponse<String> answer = new Caller(port).signIn(person.email(), Accounts.SECRET);
        assertAll(
            () -> assertTrue(landing(answer).endsWith(REFUSED), landing(answer)),
            () -> assertTrue(this.account(person.email()).isEmpty()),
            () -> assertTrue(this.recorded(AuditAction.SIGN_IN, "access_denied", AuditTrail.ANONYMOUS) > 0)
        );
    }

    @Test
    void refusesAPersonWhoseAddressAnotherAccountHas(@LocalServerPort int port) {
        Person person = person("taken", USER);
        this.signIns.admitted(new Claimed("somebody-else", new UserProfile(person.email(), "Other"), true, Role.USER));
        HttpResponse<String> answer = new Caller(port).signIn(person.email(), Accounts.SECRET);
        assertAll(
            () -> assertTrue(landing(answer).endsWith(REFUSED), landing(answer)),
            () -> assertEquals("somebody-else", this.account(person.email()).orElseThrow().getSubject())
        );
    }

    @Test
    void refusesAnAnswerWhoseStateIsNotTheOneTheSignInSent(@LocalServerPort int port) {
        Person person = person("forged", USER);
        Caller caller = new Caller(port);
        URI answer = LoginForm.answered(caller, person.email(), Accounts.SECRET);
        URI forged = UriComponentsBuilder.fromUri(answer).replaceQueryParam("state", "forged").build(true).toUri();
        assertAll(
            () -> assertTrue(landing(LoginForm.delivered(caller, forged)).endsWith(REFUSED)),
            () -> assertTrue(this.account(person.email()).isEmpty())
        );
    }

    @Test
    void refusesAnAnswerThatArrivesWithoutTheSessionThatAskedForIt(@LocalServerPort int port) {
        Person person = person("stray", USER);
        URI answer = LoginForm.answered(new Caller(port), person.email(), Accounts.SECRET);
        assertAll(
            () -> assertTrue(landing(LoginForm.delivered(new Caller(port), answer)).endsWith(REFUSED)),
            () -> assertTrue(this.account(person.email()).isEmpty())
        );
    }

    @Test
    void renewsTheLapsedTokensAndBringsTheRoleAndTheAddressUpToDate(@LocalServerPort int port) {
        Person person = person("renewed", USER);
        String moved = Accounts.fresh("moved");
        Caller caller = Caller.signedIn(port, person.email(), Accounts.SECRET);
        promotedAndMoved(person, moved);
        this.sessions.lapsed(person.email());
        HttpResponse<String> people = caller.get("/users");
        User account = this.repository.findBySubject(person.subject()).orElseThrow();
        assertAll(
            () -> assertEquals(HttpStatus.OK.value(), people.statusCode()),
            () -> assertEquals(Role.ADMIN, account.getRole()),
            () -> assertEquals(moved, account.getProfile().email()),
            () -> assertTrue(this.sessions.kept(moved))
        );
    }

    @Test
    void endsEverySessionOfAPersonTheProviderDisabledAtTheNextRenewal(@LocalServerPort int port) {
        Person person = person("disabled", USER);
        Caller here = Caller.signedIn(port, person.email(), Accounts.SECRET);
        Caller elsewhere = Caller.signedIn(port, person.email(), Accounts.SECRET);
        Realm.disabled(person.subject());
        this.sessions.lapsed(person.email());
        String reference = this.account(person.email()).orElseThrow().getReference().toString();
        assertAll(
            () -> assertTrue(landing(here.get("/tasks")).endsWith(ENDED)),
            () -> assertTrue(landing(elsewhere.get("/tasks")).endsWith(ENDED)),
            () -> assertFalse(this.sessions.kept(person.email())),
            () -> assertEquals(1, this.recorded(AuditAction.SESSION_ENDED, reference, AuditTrail.PROVIDER))
        );
    }

    @Test
    void endsTheSessionOnceTheProviderWithdrawsEveryRoleOfTheApplication(@LocalServerPort int port) {
        Person person = person("withdrawn", USER);
        Caller caller = Caller.signedIn(port, person.email(), Accounts.SECRET);
        Realm.withdrawn(person.subject(), USER);
        this.sessions.lapsed(person.email());
        assertTrue(landing(caller.get("/tasks")).endsWith(ENDED));
    }

    @Test
    void endsTheSessionEightHoursAfterItsSignIn(@LocalServerPort int port) {
        Person person = person("aged", USER);
        Caller caller = Caller.signedIn(port, person.email(), Accounts.SECRET);
        this.sessions.begun(person.email(), Instant.now().minus(Duration.ofHours(8)));
        assertAll(
            () -> assertTrue(landing(caller.get("/tasks")).endsWith(ENDED)),
            () -> assertFalse(this.sessions.kept(person.email()))
        );
    }

    @Test
    void signsOutHereAndGoesOnToSignOutAtTheProvider(@LocalServerPort int port) {
        Person person = person("leaving", USER);
        Caller caller = Caller.signedIn(port, person.email(), Accounts.SECRET);
        HttpResponse<String> answer = caller.post("/logout", "");
        URI provider = URI.create(landing(answer));
        String reference = this.account(person.email()).orElseThrow().getReference().toString();
        assertAll(
            () -> assertTrue(provider.toString().startsWith(Realm.issuer() + "/protocol/openid-connect/logout")),
            () -> assertTrue(provider.getQuery().contains("id_token_hint=")),
            () -> assertTrue(
                provider.getQuery().contains("post_logout_redirect_uri=http://localhost:%d/".formatted(port))
            ),
            () -> assertTrue(landing(caller.get("/tasks")).endsWith("/login")),
            () -> assertEquals(1, this.recorded(AuditAction.SIGN_OUT, reference, reference))
        );
    }

    private record Person(String email, String subject) {
    }
}

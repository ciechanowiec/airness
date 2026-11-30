package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.Caller;
import com.example.starter.DatabaseTest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

@DatabaseTest
class SignInTest {

    private static final String REFUSED = "/login?failed=true";

    private static final String WRONG = "not-the-password-at-all";

    private final Users users;

    private final SignIns signIns;

    private final UserRepository repository;

    private final JdbcTemplate database;

    private final WebSecurity security;

    private final PasswordEncoder encoder;

    SignInTest(
        Users users, SignIns signIns, UserRepository repository, JdbcTemplate database, WebSecurity security,
        PasswordEncoder encoder
    ) {
        this.users = users;
        this.signIns = signIns;
        this.repository = repository;
        this.database = database;
        this.security = security;
        this.encoder = encoder;
    }

    private String reference(String email) {
        return this.repository.findByProfileEmail(email).orElseThrow().getReference().toString();
    }

    private static String landing(HttpResponse<String> response) {
        return response.headers().firstValue(HttpHeaders.LOCATION).orElse("");
    }

    private long recorded(String target, String action, String outcome) {
        return Objects.requireNonNull(
            this.database.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE target = ? AND action = ? AND outcome = ?",
                Long.class, target, action, outcome
            )
        );
    }

    @Test
    void letsTheFirstAdministratorIn(@LocalServerPort int port) {
        String landed = landing(new Caller(port).signIn(Caller.ADMINISTRATOR, Caller.SECRET));
        assertTrue(landed.endsWith("/"), landed);
    }

    @Test
    void refusesAWrongPassword(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "wrong", Role.USER);
        assertTrue(landing(new Caller(port).signIn(email, WRONG)).endsWith(REFUSED));
    }

    @Test
    void refusesAnAddressNobodySignsInUnderTheSameWay(@LocalServerPort int port) {
        assertTrue(landing(new Caller(port).signIn(Accounts.fresh("nobody"), Accounts.SECRET)).endsWith(REFUSED));
    }

    @Test
    void comparesThePasswordOfALockedAccountAndRefusesItAsAWrongOne() {
        String email = Accounts.admitted(this.users, "compared", Role.USER);
        IntStream.range(0, Lockout.LIMIT).forEach(_ -> this.signIns.reserved(email));
        Comparisons comparisons = new Comparisons(this.encoder);
        AuthenticationProvider provider = this.security.signIn(this.repository, this.signIns, comparisons);
        UsernamePasswordAuthenticationToken attempt = UsernamePasswordAuthenticationToken.unauthenticated(email, WRONG);
        assertThrows(BadCredentialsException.class, () -> provider.authenticate(attempt));
        assertEquals(1, comparisons.made());
    }

    @Test
    void comparesThePasswordTypedUnderAnAddressNobodySignsInUnder() {
        Comparisons comparisons = new Comparisons(this.encoder);
        AuthenticationProvider provider = this.security.signIn(this.repository, this.signIns, comparisons);
        UsernamePasswordAuthenticationToken attempt = UsernamePasswordAuthenticationToken.unauthenticated(
            Accounts.fresh("unknown"), Accounts.SECRET
        );
        assertThrows(BadCredentialsException.class, () -> provider.authenticate(attempt));
        assertEquals(1, comparisons.made());
    }

    @Test
    void letsAnAccountInUnderAnyCaseOfItsAddress(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "case", Role.USER);
        String landed = landing(new Caller(port).signIn(email.toUpperCase(Locale.ROOT), Accounts.SECRET));
        assertTrue(landed.endsWith("/"), landed);
    }

    @Test
    void locksAnAccountAfterTooManyRefusedSignIns(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "guessed", Role.USER);
        Caller guesser = new Caller(port);
        IntStream.range(0, Lockout.LIMIT).forEach(_ -> guesser.signIn(email, WRONG));
        assertTrue(landing(new Caller(port).signIn(email, Accounts.SECRET)).endsWith(REFUSED));
    }

    @Test
    void refusesTheRightPasswordWhileEveryAttemptIsTakenByOthersStillBeingCompared(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "raced", Role.USER);
        IntStream.range(0, Lockout.LIMIT).forEach(_ -> this.signIns.reserved(email));
        assertTrue(landing(new Caller(port).signIn(email, Accounts.SECRET)).endsWith(REFUSED));
    }

    @Test
    void recordsThatAnAccountWasLocked(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "locked", Role.USER);
        Caller guesser = new Caller(port);
        IntStream.range(0, Lockout.LIMIT).forEach(_ -> guesser.signIn(email, WRONG));
        assertEquals(1, this.recorded(this.reference(email), "ACCOUNT_LOCKED", "SUCCEEDED"));
    }

    @Test
    void refusesASessionReplayedAfterSigningOut(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "departed", Role.USER);
        Caller reader = Caller.signedIn(port, email, Accounts.SECRET);
        Caller replayer = reader.copied();
        reader.post("/logout", "");
        assertTrue(landing(replayer.get("/tasks")).endsWith("/login"));
    }

    @Test
    void startsTheCountAgainOnceASignInIsLetIn(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "recovered", Role.USER);
        Caller caller = new Caller(port);
        caller.signIn(email, WRONG);
        caller.signIn(email, Accounts.SECRET);
        assertEquals(
            0,
            this.database.queryForObject("SELECT failed_attempts FROM app_user WHERE email = ?", Integer.class, email)
        );
    }

    @Test
    void recordsASignInThatWasLetIn(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "recorded", Role.USER);
        new Caller(port).signIn(email, Accounts.SECRET);
        assertEquals(1, this.recorded(email, "SIGN_IN", "SUCCEEDED"));
    }

    @Test
    void recordsASignInThatWasRefused(@LocalServerPort int port) {
        String email = Accounts.admitted(this.users, "refused", Role.USER);
        new Caller(port).signIn(email, WRONG);
        assertEquals(1, this.recorded(email, "SIGN_IN", "REFUSED"));
    }

    // The application's encoder, counting the comparisons it makes, because a comparison is what a refusal costs.
    private static final class Comparisons implements PasswordEncoder {

        private final PasswordEncoder encoder;

        private final AtomicInteger count;

        Comparisons(PasswordEncoder encoder) {
            this.encoder = encoder;
            this.count = new AtomicInteger();
        }

        int made() {
            return this.count.get();
        }

        @Override
        public @Nullable String encode(@Nullable CharSequence password) {
            return this.encoder.encode(password);
        }

        @Override
        public boolean matches(@Nullable CharSequence password, @Nullable String hash) {
            this.count.incrementAndGet();
            return this.encoder.matches(password, hash);
        }
    }
}

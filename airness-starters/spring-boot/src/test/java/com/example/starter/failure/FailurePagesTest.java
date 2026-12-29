package com.example.starter.failure;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.Caller;
import com.example.starter.DatabaseTest;
import com.example.starter.identity.Accounts;
import com.example.starter.identity.Role;
import com.example.starter.identity.SignIns;
import com.example.starter.identity.StoredSessions;
import eu.ciechanowiec.airness.spring.ExpectedServerError;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.LocalDate;
import org.apache.catalina.core.ContainerBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;

@DatabaseTest
class FailurePagesTest {

    private final SignIns signIns;

    private final JdbcTemplate database;

    private final Clock clock;

    private final StoredSessions sessions;

    FailurePagesTest(
        SignIns signIns,
        JdbcTemplate database,
        Clock clock,
        FindByIndexNameSessionRepository<? extends Session> sessions
    ) {
        this.signIns = signIns;
        this.database = database;
        this.clock = clock;
        this.sessions = new StoredSessions(sessions);
    }

    @Test
    void answersAnAddressNobodyMapsAsMissing(@LocalServerPort int port) {
        HttpResponse<String> answer = Caller.administrator(port).get("/nowhere");
        assertAll(
            () -> assertEquals(HttpStatus.NOT_FOUND.value(), answer.statusCode()),
            () -> assertTrue(answer.body().contains("Nothing is to be found at this address."))
        );
    }

    @Test
    void answersARequestForTheFailurePageItselfAsMissing(@LocalServerPort int port) {
        assertEquals(HttpStatus.NOT_FOUND.value(), new Caller(port).get("/error").statusCode());
    }

    // A test fails on any error the application logs, so this holds the request to be refused without one.
    @ParameterizedTest
    @ValueSource(strings = {"PUT", "PATCH", "DELETE"})
    void refusesAFormWithABrokenEscapeRatherThanFailing(String method, @LocalServerPort int port) {
        HttpResponse<String> answer = new Caller(port).forged(method, "/", "a=% x");
        assertEquals(HttpStatus.FORBIDDEN.value(), answer.statusCode());
    }

    @Test
    void answersAPostWithoutATokenAsForbidden(@LocalServerPort int port) {
        HttpResponse<String> answer = new Caller(port).forged("POST", "/language", "language=POLISH&back=/");
        assertAll(
            () -> assertEquals(HttpStatus.FORBIDDEN.value(), answer.statusCode()),
            () -> assertTrue(answer.body().contains("This is not yours to open."))
        );
    }

    @Test
    @ExpectedServerError(
        logger = ContainerBase.class,
        reason = "the servlet container reports the fault before it hands the request to the fault page"
    )
    @ExpectedServerError(
        logger = FailurePages.class,
        reason = "the fault page logs the refusal under the reference it hands the reader"
    )
    void answersAFaultWithTheReferenceItWasReportedUnder(@LocalServerPort int port) {
        // A reader whose account no longer has the address they signed in under is somebody the application
        // layer cannot name as the owner of a task, so writing one ends in that refusal, a fault the reader is
        // given a reference for.
        String email = Accounts.admitted(this.signIns, "unaccounted", Role.USER);
        Caller reader = Caller.signedIn(port, email, Accounts.SECRET);
        this.database.update("UPDATE app_user SET email = ? WHERE email = ?", Accounts.fresh("moved"), email);
        String dueOn = LocalDate.now(this.clock).plusDays(1).toString();
        HttpResponse<String> answer = reader.post(
            "/tasks", "title=Fault&description=&status=OPEN&dueOn=%s&version=0".formatted(dueOn)
        );
        assertAll(
            () -> assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), answer.statusCode()),
            () -> assertTrue(answer.body().contains("when you report it")),
            () -> assertFalse(answer.body().contains("IllegalStateException"))
        );
    }

    @Test
    @ExpectedServerError(
        logger = FailurePages.class,
        reason = "a provider that cannot be reached refuses the request, which the failure page reports"
    )
    void answersARequestTheProviderCannotRenewAsUnavailableAndKeepsTheSession(@LocalServerPort int port) {
        String email = Accounts.admitted(this.signIns, "unreached", Role.USER);
        Caller reader = Caller.signedIn(port, email, Accounts.SECRET);
        this.sessions.unreachable(email);
        HttpResponse<String> answer = reader.get("/tasks");
        assertAll(
            () -> assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), answer.statusCode()),
            () -> assertTrue(answer.body().contains("when you report it")),
            () -> assertTrue(this.sessions.kept(email))
        );
    }
}

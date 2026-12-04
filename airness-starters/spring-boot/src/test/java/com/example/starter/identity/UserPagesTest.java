package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import com.example.starter.Caller;
import com.example.starter.Containers;
import com.example.starter.DatabaseTest;
import com.example.starter.Mailbox;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class UserPagesTest {

    private static final String USERS = "/users";

    private static final String TEST_EMAIL = USERS + "/test-email";

    // A day, a month and a year, then the time, as the column of the last sign-in draws them.
    private static final Pattern SIGNED_IN = Pattern.compile("\\d{1,2} \\w{3} \\d{4}, \\d{2}:\\d{2}");

    private final SignIns signIns;

    private final JdbcClient database;

    UserPagesTest(SignIns signIns, JdbcClient database) {
        this.signIns = signIns;
        this.database = database;
    }

    private static String landing(HttpResponse<String> response) {
        return response.headers().firstValue(HttpHeaders.LOCATION).orElse("");
    }

    // Posts for a test email while the mail server refuses every letter, and lets it take them again afterwards.
    private static HttpResponse<String> refused(Caller caller) {
        Mailbox.refuse();
        try {
            return caller.post(TEST_EMAIL, "");
        } finally {
            Mailbox.accept();
        }
    }

    // How many test emails the audit trail records with the given outcome, sent by anybody to their own account.
    private long attempts(String outcome) {
        return this.database.sql(
            "SELECT count(*) FROM audit_event WHERE action = 'TEST_EMAIL' AND actor = target AND outcome = :outcome"
        ).param("outcome", outcome)
            .query(Long.class)
            .single();
    }

    @Test
    void showsEveryAccountToAnAdministratorWithWhenItLastSignedIn(@LocalServerPort int port) {
        // Named to sort first, so it is on the first page however many accounts the suite has written.
        String awaiting = Accounts.fresh("awaiting");
        this.signIns.awaiting(new UserProfile(awaiting, "Aaa Awaiting"), Role.USER);
        String page = Caller.administrator(port).get(USERS).body();
        assertAll(
            () -> assertTrue(page.contains(Caller.ADMINISTRATOR), page),
            () -> assertTrue(page.contains(awaiting), page),
            () -> assertTrue(page.contains("not yet"), page),
            () -> assertTrue(SIGNED_IN.matcher(page).find(), page)
        );
    }

    @Test
    void offersNoWayToChangeAnAccountButATestEmail(@LocalServerPort int port) {
        String page = Caller.administrator(port).get(USERS).body();
        String others = page.replace("action=\"" + TEST_EMAIL + "\"", "");
        assertAll(
            () -> assertTrue(page.contains("action=\"" + TEST_EMAIL + "\""), page),
            () -> assertTrue(page.contains("Send me a test email"), page),
            () -> assertFalse(others.contains("action=\"/users"), page),
            () -> assertFalse(page.contains("href=\"/users/"), page)
        );
    }

    @Test
    void refusesTheAccountsToAUser(@LocalServerPort int port) {
        String email = Accounts.admitted(this.signIns, "curious", Role.USER);
        HttpResponse<String> answer = Caller.signedIn(port, email, Accounts.SECRET).get(USERS);
        assertEquals(HttpStatus.FORBIDDEN.value(), answer.statusCode());
    }

    @Test
    void sendsAnAdministratorATestEmailAtTheirOwnAddress(@LocalServerPort int port) {
        long sent = this.attempts("SUCCEEDED");
        Mailbox.empty();
        Caller administrator = Caller.administrator(port);
        HttpResponse<String> answer = administrator.post(TEST_EMAIL, "");
        String letters = Mailbox.letters();
        String page = administrator.get(USERS + "?notice=TEST_EMAIL_SENT").body();
        assertAll(
            () -> assertTrue(landing(answer).endsWith(USERS + "?notice=TEST_EMAIL_SENT"), landing(answer)),
            () -> assertTrue(letters.contains("\"total\":1,"), letters),
            () -> assertTrue(letters.contains("\"From\":{\"Name\":\"\",\"Address\":\"" + Containers.SENDER), letters),
            () -> assertTrue(letters.contains("\"To\":[{\"Name\":\"\",\"Address\":\"" + Caller.ADMINISTRATOR), letters),
            () -> assertTrue(letters.contains("\"Subject\":\"Starter can send you email\""), letters),
            () -> assertEquals(sent + 1, this.attempts("SUCCEEDED")),
            () -> assertTrue(page.contains("A test email is on its way to your address."), page)
        );
    }

    @Test
    void saysWhenTheServerDoesNotTakeTheTestEmail(@LocalServerPort int port) {
        long refused = this.attempts("REFUSED");
        Caller administrator = Caller.administrator(port);
        HttpResponse<String> answer = refused(administrator);
        String page = administrator.get(USERS + "?notice=TEST_EMAIL_FAILED").body();
        assertAll(
            () -> assertTrue(landing(answer).endsWith(USERS + "?notice=TEST_EMAIL_FAILED"), landing(answer)),
            () -> assertEquals(refused + 1, this.attempts("REFUSED")),
            () -> assertTrue(page.contains("role=\"alert\""), page),
            () -> assertTrue(page.contains("The test email could not be sent."), page)
        );
    }

    @Test
    void refusesATestEmailToAUser(@LocalServerPort int port) {
        String email = Accounts.admitted(this.signIns, "tester", Role.USER);
        Mailbox.empty();
        HttpResponse<String> answer = Caller.signedIn(port, email, Accounts.SECRET).post(TEST_EMAIL, "");
        String letters = Mailbox.letters();
        assertAll(
            () -> assertEquals(HttpStatus.FORBIDDEN.value(), answer.statusCode()),
            () -> assertTrue(letters.contains("\"total\":0,"), letters)
        );
    }
}

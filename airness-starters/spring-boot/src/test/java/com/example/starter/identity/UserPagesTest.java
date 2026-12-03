package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.Caller;
import com.example.starter.DatabaseTest;
import java.net.http.HttpResponse;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;

@DatabaseTest
class UserPagesTest {

    private static final String USERS = "/users";

    // A day, a month and a year, then the time, as the column of the last sign-in draws them.
    private static final Pattern SIGNED_IN = Pattern.compile("\\d{1,2} \\w{3} \\d{4}, \\d{2}:\\d{2}");

    private final SignIns signIns;

    UserPagesTest(SignIns signIns) {
        this.signIns = signIns;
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
    void offersNoWayToChangeAnAccount(@LocalServerPort int port) {
        String page = Caller.administrator(port).get(USERS).body();
        assertAll(
            () -> assertFalse(page.contains("action=\"/users"), page),
            () -> assertFalse(page.contains("href=\"/users/"), page)
        );
    }

    @Test
    void refusesTheAccountsToAUser(@LocalServerPort int port) {
        String email = Accounts.admitted(this.signIns, "curious", Role.USER);
        HttpResponse<String> answer = Caller.signedIn(port, email, Accounts.SECRET).get(USERS);
        assertEquals(HttpStatus.FORBIDDEN.value(), answer.statusCode());
    }
}

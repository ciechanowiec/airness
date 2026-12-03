package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.Caller;
import com.example.starter.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

@DatabaseTest
class AccountPagesTest {

    private final SignIns signIns;

    AccountPagesTest(SignIns signIns) {
        this.signIns = signIns;
    }

    @Test
    void showsTheNameAndTheAddressTheProviderGave(@LocalServerPort int port) {
        String email = Accounts.admitted(this.signIns, "reader", Role.USER);
        String page = Caller.signedIn(port, email, Accounts.SECRET).get("/account").body();
        assertAll(() -> assertTrue(page.contains(email), page), () -> assertTrue(page.contains("Test reader"), page));
    }

    @Test
    void asksForNoPassword(@LocalServerPort int port) {
        String email = Accounts.admitted(this.signIns, "passwordless", Role.USER);
        String page = Caller.signedIn(port, email, Accounts.SECRET).get("/account").body();
        assertFalse(page.contains("type=\"password\""), page);
    }
}

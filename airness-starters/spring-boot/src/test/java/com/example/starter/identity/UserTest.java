package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class UserTest {

    private static final UserProfile ADA = new UserProfile("ada@example.test", "Ada");

    private static User account() {
        return new User(User.UNBOUND, ADA, Role.USER, Instant.now());
    }

    @Test
    void staysTheSameAccountWhenTheProviderDescribesItAnew() {
        User account = account();
        User described = account.describedBy(new Claimed("subject", ADA, true, Role.ADMIN));
        assertAll(
            () -> assertEquals(account, described),
            () -> assertEquals(account.hashCode(), described.hashCode()),
            () -> assertEquals("subject", described.getSubject()),
            () -> assertEquals(Role.ADMIN, described.getRole()),
            () -> assertEquals(account.getCreatedAt(), described.getCreatedAt())
        );
    }

    @Test
    void isAnotherAccountThanOneAdmittedSeparately() {
        assertNotEquals(account(), account());
    }

    @Test
    void isNoOtherKindOfObject() {
        User account = account();
        Object reference = account.getReference();
        assertNotEquals(account, reference, "an account equals only an account, not even the reference it is known by");
    }
}

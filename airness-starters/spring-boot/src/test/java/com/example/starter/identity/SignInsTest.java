package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.DatabaseTest;
import com.example.starter.audit.AuditAction;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

// The accounts as the provider describes them, written through the application layer the sign-in calls.
@DatabaseTest
class SignInsTest {

    private static final String RECORDED = "SELECT COUNT(*) FROM audit_event WHERE action = ? AND target = ?";

    private final SignIns signIns;

    private final JdbcTemplate database;

    SignInsTest(SignIns signIns, JdbcTemplate database) {
        this.signIns = signIns;
        this.database = database;
    }

    private static Claimed claimed(String subject, String email, boolean verified) {
        return new Claimed(subject, new UserProfile(email, "Spec person"), verified, Role.USER);
    }

    private static String subject() {
        return UUID.randomUUID().toString();
    }

    private long recorded(AuditAction action, User account) {
        return Objects.requireNonNull(
            this.database.queryForObject(RECORDED, Long.class, action.name(), account.getReference().toString())
        );
    }

    @Test
    void writesNothingForASignInThatChangesNothing() {
        Claimed claimed = claimed(subject(), Accounts.fresh("unchanged"), true);
        User first = this.signIns.admitted(claimed);
        User second = this.signIns.admitted(claimed);
        assertAll(
            () -> assertEquals(first, second),
            () -> assertEquals(0, this.recorded(AuditAction.ACCOUNT_RESTATED, first)),
            () -> assertEquals(0, this.recorded(AuditAction.ROLE_CHANGED, first))
        );
    }

    @Test
    void recordsAChangedNameApartFromAChangedRole() {
        String subject = subject();
        String email = Accounts.fresh("renamed");
        User account = this.signIns.admitted(claimed(subject, email, true));
        this.signIns.admitted(new Claimed(subject, new UserProfile(email, "Spec renamed"), true, Role.USER));
        this.signIns.admitted(new Claimed(subject, new UserProfile(email, "Spec renamed"), true, Role.ADMIN));
        assertAll(
            () -> assertEquals(1, this.recorded(AuditAction.ACCOUNT_RESTATED, account)),
            () -> assertEquals(1, this.recorded(AuditAction.ROLE_CHANGED, account))
        );
    }

    @Test
    void bindsNoAccountByAnAddressTheProviderDidNotVerify() {
        String email = Accounts.fresh("unverified");
        this.signIns.awaiting(new UserProfile(email, "Spec person"), Role.USER);
        assertThrows(
            IllegalStateException.class, () -> this.signIns.admitted(claimed(subject(), email, false))
        );
    }

    @Test
    void writesNoAccountAtAnAddressTheProviderDidNotVerify() {
        String email = Accounts.fresh("unconfirmed");
        assertAll(
            () -> assertThrows(
                IllegalStateException.class, () -> this.signIns.admitted(claimed(subject(), email, false))
            ),
            () -> assertFalse(this.signIns.known(email))
        );
    }

    @Test
    void movesNoAccountToAnAddressTheProviderDidNotVerify() {
        String subject = subject();
        this.signIns.admitted(claimed(subject, Accounts.fresh("settled"), true));
        String moved = Accounts.fresh("unconfirmed-move");
        assertAll(
            () -> assertThrows(
                IllegalStateException.class, () -> this.signIns.admitted(claimed(subject, moved, false))
            ),
            () -> assertFalse(this.signIns.known(moved))
        );
    }

    @Test
    void movesNoAccountToAnAddressAnotherAccountHas() {
        String subject = subject();
        String taken = Accounts.fresh("taken");
        this.signIns.admitted(claimed(subject(), taken, true));
        this.signIns.admitted(claimed(subject, Accounts.fresh("mover"), true));
        assertThrows(
            IllegalStateException.class, () -> this.signIns.admitted(claimed(subject, taken, true))
        );
    }

    @Test
    void writesNoAccountAwaitingASignInAtAnAddressAnotherAccountHas() {
        String email = Accounts.fresh("awaited");
        this.signIns.awaiting(new UserProfile(email, "Spec person"), Role.USER);
        assertAll(
            () -> assertTrue(this.signIns.known(email)),
            () -> assertThrows(
                IllegalStateException.class,
                () -> this.signIns.awaiting(new UserProfile(email, "Spec person"), Role.USER)
            )
        );
    }

    @Test
    void namesAnAddressNoAccountHasByTheAddressItself() {
        String email = Accounts.fresh("nobody");
        this.signIns.signedOut(email);
        this.signIns.ended(email);
        assertAll(
            () -> assertFalse(this.signIns.known(email)),
            () -> assertEquals(
                2L,
                this.database.queryForObject("SELECT COUNT(*) FROM audit_event WHERE target = ?", Long.class, email)
            )
        );
    }

    @Test
    void keepsTheAccountsOfTwoSubjectsApart() {
        User first = this.signIns.admitted(claimed(subject(), Accounts.fresh("first"), true));
        User second = this.signIns.admitted(claimed(subject(), Accounts.fresh("second"), true));
        assertNotEquals(first, second);
    }
}

package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RoleTest {

    @Test
    void namesTheKeyItsWordingIsWrittenUnder() {
        assertEquals("identity.role.user", Role.USER.key());
    }

    @Test
    void grantsTheRoleThatMayDoMoreWhereTheProviderGrantsBoth() {
        assertEquals(Optional.of(Role.ADMIN), Role.grantedBy(List.of("user", "admin")));
    }

    @Test
    void grantsTheRoleTheProviderNames() {
        assertEquals(Optional.of(Role.USER), Role.grantedBy(List.of("offline_access", "user")));
    }

    @Test
    void grantsNothingWhereTheProviderNamesNoRoleOfTheApplication() {
        assertTrue(Role.grantedBy(List.of("editor", "ADMIN")).isEmpty());
    }
}

package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.DatabaseTest;
import com.example.starter.Realm;
import java.net.InetAddress;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;

// The client of the application at the provider, read from the configuration of the suite's own Keycloak, which
// names its issuer after the address it is asked at.
@DatabaseTest
class RegistrationsTest {

    private static Registrations at(String internalOrigin) {
        return new Registrations(
            new SignInSettings(Realm.issuer(), Realm.CLIENT, "secret", "roles", "", internalOrigin)
        );
    }

    @Test
    void readsTheClientOnceFromTheConfigurationAtTheInternalOrigin() {
        Registrations registrations = at(Realm.origin());
        ClientRegistration first = Objects.requireNonNull(registrations.findByRegistrationId(Registrations.ID));
        ClientRegistration second = registrations.findByRegistrationId(Registrations.ID);
        assertAll(
            () -> assertSame(first, second),
            () -> assertEquals(Realm.issuer(), first.getProviderDetails().getIssuerUri()),
            () -> assertTrue(first.getClientSettings().isRequireProofKey()),
            () -> assertTrue(first.getProviderDetails().getConfigurationMetadata().containsKey("end_session_endpoint"))
        );
    }

    @Test
    void answersNothingForAnotherRegistration() {
        assertNull(at("").findByRegistrationId("another"));
    }

    @Test
    void refusesAProviderThatNamesItselfOtherwise() {
        // Asked at the loopback address rather than at localhost, the provider names itself after that address.
        String loopback = InetAddress.getLoopbackAddress().getHostAddress();
        Registrations registrations = at(Realm.origin().replace("localhost", loopback));
        assertThrows(IllegalStateException.class, () -> registrations.findByRegistrationId(Registrations.ID));
    }
}

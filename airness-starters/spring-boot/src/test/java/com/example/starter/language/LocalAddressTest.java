package com.example.starter.language;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LocalAddressTest {

    private static final URI HOME = URI.create("/");

    @Test
    void keepsAPathOfThisApplication() {
        assertEquals(URI.create("/tasks?status=OPEN"), LocalAddress.of("/tasks?status=OPEN").address());
    }

    @Test
    void refusesAnAddressNamingAnotherHostByItsScheme() {
        assertEquals(HOME, LocalAddress.of("https://elsewhere.test/").address());
    }

    @Test
    void refusesAnAddressNamingAnotherHostByTwoSlashes() {
        assertEquals(HOME, LocalAddress.of("//elsewhere.test/").address());
    }

    @Test
    void refusesAnAddressABrowserReadsAsAnotherHostByABackslash() {
        assertEquals(HOME, LocalAddress.of("/\\elsewhere.test/").address());
    }

    @Test
    void refusesAnAddressABrowserReadsAsAnotherHostOnceItLeavesOutATab() {
        assertEquals(HOME, LocalAddress.of("/\t/elsewhere.test/").address());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/tasks\"", "/tasks\\", "/tasks%", "/the tasks", "/tasks\0"})
    void answersTheHomePageToATextThatIsNoAddress(String asked) {
        assertEquals(HOME, LocalAddress.of(asked).address());
    }
}

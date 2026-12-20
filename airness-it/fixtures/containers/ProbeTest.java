package org.sample.probe;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ProbeTest {

    @Test
    void addsTwoNumbers() {
        assertEquals(3, Math.addExact(1, 2));
    }
}

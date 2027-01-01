package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UnwrappedTextTest {

    @Test
    void joinsTheLinesOfAParagraph() {
        assertEquals(
            "The above copyright notice and this permission notice shall be included in all copies of it.\n\nEnd.",
            UnwrappedText.of(
                "  The above copyright notice and this permission notice "
                    + "shall be\n  included in all copies of it.\n\n  End.\n"
            )
        );
    }

    @Test
    void removesTheIndentLeftOnceALineWithoutOneJoinedTheLineBefore() {
        assertEquals(
            "The above copyright notice and this permission notice shall be included in all copies of it.\n\nEnd.",
            UnwrappedText.of(
                " The above copyright notice and this permission notice "
                    + "shall be\nincluded in all copies of it.\n\n End.\n"
            )
        );
    }

    @Test
    void joinsAWordDividedAtItsHyphen() {
        assertEquals(
            "Each contributor grants to you a perpetual, worldwide, royalty-free and non-exclusive license.",
            UnwrappedText.of(
                "Each contributor grants to you a perpetual, worldwide, royalty-free and non-\nexclusive license."
            )
        );
    }

    @Test
    void keepsTheBreaksThatCarryMeaning() {
        String text = """
            Redistribution and use are permitted provided that the following conditions are met:
            1. Redistributions of source code must retain the above notice, and this one, too.
            2. Redistributions in binary form must reproduce the above notice, and this one too
            Copyright (c) 2020 Ada, who wrote a very long line about the work and all its owners
            All rights reserved.
            ====================================================================================
            zlib      1.3.1     zlib      https://zlib.net
            License: MIT, as stated in the file of that name that stands beside this one, always
            https://example.org/license""";
        assertEquals(text, UnwrappedText.of(text));
    }

    @Test
    void keepsShortLinesThatNoPageEnded() {
        assertEquals(
            "Apache License\nVersion 2.0, January 2004", UnwrappedText.of("Apache License\nVersion 2.0, January 2004")
        );
        assertEquals("", UnwrappedText.of("\n\n"));
    }
}

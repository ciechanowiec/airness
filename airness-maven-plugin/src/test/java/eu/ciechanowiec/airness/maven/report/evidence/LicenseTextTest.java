package eu.ciechanowiec.airness.maven.report.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A license file is recognized by the published text alone: what each copy fills in is passed over, and any other word
 * more or less leaves it unrecognized.
 */
class LicenseTextTest {

    private static final String MIT = "MIT";
    private static final String TITLE = "MIT License";

    @ParameterizedTest
    @ValueSource(
        strings = {
            "MIT", "ISC", "0BSD", "BSD-2-Clause", "BSD-3-Clause", "Apache-2.0", "MPL-2.0", "CC0-1.0", "BlueOak-1.0.0"
        }
    )
    void recognizesThePublishedText(String identifier) {
        assertEquals(Optional.of(identifier), LicenseText.identifier(text(identifier)));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "", "The MIT License (MIT)\n\nCopyright (c) 2016 Cherry Ng\n\n",
            "Copyright Brian White. All rights reserved.\n\n", "MIT License\n===========\n\n© Sample Authors\n",
            "\r\n\r\nCopyright 2012 Sample Author\r\nAll rights reserved.\r\n"
        }
    )
    void passesOverTheTitleAndWhoHoldsTheCopyright(String head) {
        assertEquals(Optional.of(MIT), LicenseText.identifier(head + body()));
    }

    @Test
    void passesOverLayoutCaseAndTheSchemeOfAnAddress() {
        assertEquals(Optional.of(MIT), LicenseText.identifier(body().replaceAll("\\s+", "\n  ").replace('"', '\'')));
        assertEquals(
            Optional.of("MPL-2.0"), LicenseText.identifier(text("MPL-2.0").replace("https://", "http://"))
        );
        assertEquals(
            Optional.of("Apache-2.0"),
            LicenseText.identifier(text("Apache-2.0").replace("[yyyy] [name of copyright owner]", "2026 Sample, Inc."))
        );
    }

    @Test
    void refusesATextWithOneOtherWordOrOneMoreCondition() {
        assertEquals(Optional.empty(), LicenseText.identifier(body().replace("free of charge", "for a charge")));
        assertEquals(Optional.empty(), LicenseText.identifier(body() + "\nThe Software shall be used for Good."));
        assertEquals(Optional.empty(), LicenseText.identifier("Not for commercial use.\n\n" + body()));
        assertEquals(Optional.empty(), LicenseText.identifier(text("ISC") + '\n' + body()));
        assertEquals(Optional.empty(), LicenseText.identifier("Licensed under the MIT license.\n"));
        assertEquals(Optional.empty(), LicenseText.identifier(""));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "Copyright (c) 2020 Foo. Non-commercial use only, all other use requires a paid license.",
            "Copyright holders forbid any commercial use of this software.",
            "Copyright 2021 Bar: the files in lib/ are licensed under GPL-3.0-only.",
            "(c) You may not sell the Software.", "Copyright 2020 Foo. Ask before you ship it."
        }
    )
    void refusesAConditionWrittenAsACopyrightLine(String condition) {
        assertEquals(Optional.empty(), LicenseText.identifier(condition + "\n\n" + body()));
        assertEquals(Optional.empty(), LicenseText.identifier(body() + '\n' + condition));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "Copyright (c) 2015-2026 Sample, Inc. and its affiliates (https://sample.org/license)",
            "Copyright &copy; 2017, [Ian Storm Taylor](https://ianstormtaylor.com)", "(c) 2020 J. Sample Jr.",
            "Portions Copyright (C) Sample Foundation",
            "Copyright © 2016 Sample <mail@sample.org>. All rights reserved."
        }
    )
    void passesOverWhoHoldsTheCopyrightInEveryUsualForm(String statement) {
        assertEquals(Optional.of(MIT), LicenseText.identifier(statement + "\n\n" + body()));
    }

    @Test
    void readsTheLetteredClausesOfAWrappedApacheLicense() {
        String wrapped = text("Apache-2.0").replaceAll("(.{40,70}?) ", "$1\n      ");
        assertEquals(Optional.of("Apache-2.0"), LicenseText.identifier(wrapped));
        assertTrue(wrapped.contains("(c) You must retain"));
        assertEquals(
            Optional.empty(), LicenseText.identifier(wrapped.replace("(c) You must retain", "(c) You may drop"))
        );
    }

    @Test
    @Timeout(5)
    void readsALongRunOfBlanksInLinearTime() {
        assertEquals(Optional.empty(), LicenseText.identifier("x" + " ".repeat(260_000) + "x"));
        assertEquals(Optional.empty(), LicenseText.identifier("Copyright " + "- ".repeat(130_000) + "x"));
    }

    @Test
    void refusesATextPublishedUnderSeveralIdentifiers() {
        assertEquals(Optional.empty(), LicenseText.identifier(text("LGPL-3.0-only")));
    }

    private static String text(String identifier) {
        return SpdxLicenses.text(identifier).orElseThrow();
    }

    private static String body() {
        String text = text(MIT);
        assertTrue(text.contains(TITLE));
        return text.substring(text.indexOf("Permission is hereby granted"));
    }
}

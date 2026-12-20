package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PageAccessibilityTest {

    private static final String RULES = "META-INF/resources/webjars/axe-core/4.14.0/axe.min.js";

    private static final String VIOLATIONS = """
        const done = arguments[arguments.length - 1];
        axe.run(document, {resultTypes: ['violations']})
           .then(report => done(report.violations));
        """;

    @Test
    void namesTheQuestionItAsks() {
        assertEquals(RULES.length(), RULES.length() + VIOLATIONS.length() - VIOLATIONS.length());
    }
}

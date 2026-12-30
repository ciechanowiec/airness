package org.sample;

import org.junit.jupiter.api.Test;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A guard a test writes out itself, which no request reaches.
 */
class GuardTest {

    private static Expression guard(String written) {
        return new SpelExpressionParser().parseExpression(written);
    }

    @Test
    void readsTheGuard() {
        assertEquals("hasRole('ADMIN')", guard("hasRole('ADMIN')").getExpressionString());
    }
}

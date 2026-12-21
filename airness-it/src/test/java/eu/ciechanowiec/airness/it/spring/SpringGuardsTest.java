package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringGuardsTest {

    private static final String MAIN = "src/main/java/org/sample/";
    private static final String STAGE = "add";
    private static final String EVERYTHING = "--all";
    private static final String SOURCE_GOAL = "airness:spring-source";
    private static final String GUARD = "@GUARD@";

    private static final String REACH = """
        package org.sample;

        import org.springframework.stereotype.Service;

        /**
         * What every guard of this application delegates its decision to.
         */
        @Service
        public final class Reach {

            /**
             * Answers whether the caller reaches the thing under the given reference.
             *
             * @param reference what the caller asked for
             * @return whether they may
             */
            public boolean granted(String reference) {
                return !reference.isEmpty();
            }
        }
        """;

    private static final String GUARDS_CONFIGURATION = """
        package org.sample;

        import org.springframework.context.annotation.Configuration;
        import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

        /**
         * What turns the guards of this application on.
         */
        @Configuration(proxyBeanMethods = false)
        @EnableMethodSecurity(prePostEnabled = true)
        public final class Guards {
        }
        """;

    private static final String LEDGERS = """
        package org.sample;

        import org.springframework.security.access.prepost.PreAuthorize;
        import org.springframework.stereotype.Service;

        /**
         * A service whose guard delegates its decision to a bean.
         */
        @Service
        public class Ledgers {

            /**
             * Answers the ledger under the given reference.
             *
             * @param reference the ledger asked for
             * @return that ledger
             */
            @PreAuthorize("@GUARD@")
            public String read(String reference) {
                return reference;
            }
        }
        """;

    private static final String ACCOUNTS = """
        package org.sample;

        import org.springframework.security.access.prepost.PreAuthorize;
        import org.springframework.stereotype.Service;

        /**
         * A service whose guard delegates its decision to a bean the application declares.
         */
        @Service
        public class Accounts {

            /**
             * Answers the account under the given reference.
             *
             * @param reference the account asked for
             * @return that account
             */
            @PreAuthorize("@reach.granted('account')")
            public String read(String reference) {
                return reference;
            }
        }
        """;

    private static final String LEDGER = """
        package org.sample;

        import org.springframework.security.access.prepost.PreAuthorize;
        import org.springframework.stereotype.Service;

        /**
         * A service that guards one of its methods and not the other.
         */
        @Service
        public class Ledger {

            /**
             * Answers only an administrator.
             *
             * @return the answer
             */
            @PreAuthorize("hasRole('ADMIN')")
            public String settled() {
                return "settled";
            }

            /**
             * Answers whoever asks, which nobody decided.
             *
             * @return the answer
             */
            public String owing() {
                return "owing";
            }
        }
        """;

    private static final String UNOBLIGED = """
        package org.sample;

        import org.springframework.stereotype.Service;

        /**
         * A service that guards nothing, and so owes nothing.
         */
        @Service
        public class Unobliged {

            /**
             * Answers whoever asks.
             *
             * @return the answer
             */
            public String first() {
                return "first";
            }

            /**
             * Answers whoever asks.
             *
             * @return the answer
             */
            public String second() {
                return "second";
            }
        }
        """;

    private static final String ONWARD = """
        package org.sample;

        import org.springframework.stereotype.Controller;
        import org.springframework.web.bind.annotation.GetMapping;
        import org.springframework.web.bind.annotation.RequestParam;

        /**
         * A controller sending a reader wherever a link says.
         */
        @Controller
        public class Onward {

            /**
             * Sends the reader on to whatever the link named.
             *
             * @param to where the link says to go
             * @return the target
             */
            @GetMapping("/onward")
            public String onward(@RequestParam(name = "to", required = false) String to) {
                return "redirect:" + to;
            }
        }
        """;

    private static final String GUARDED = """
        package org.sample;

        import org.springframework.security.access.prepost.PreAuthorize;
        import org.springframework.stereotype.Service;

        /**
         * A service guarded by a role nothing declares.
         */
        @Service
        public class Guarded {

            /**
             * Answers only to a role nobody holds.
             *
             * @return the answer
             */
            @PreAuthorize("hasRole('NOBODY')")
            public String answer() {
                return "answer";
            }
        }
        """;

    @Test
    void aGuardNamingABeanNothingDeclaresFailsTheContextGoal() {
        assertEquals(1, Run.GUARD_BEAN.status(), Run.GUARD_BEAN::toString);
    }

    @Test
    void theOffenceNamesTheBeanAndTheMethodThatAskedForIt() {
        assertTrue(
            Run.GUARD_BEAN.matches("org.sample.Ledgers#read: the security expression calls @raech"),
            Run.GUARD_BEAN::toString
        );
    }

    @Test
    void theOffenceSaysWhatTheGuardDoesInsteadOfDeciding() {
        assertTrue(Run.GUARD_BEAN.matches("declares no bean under that name"), Run.GUARD_BEAN::toString);
    }

    @Test
    void aGuardTheContainerCanEvaluateIsNotReported() {
        assertFalse(Run.GUARD_BEAN.matches("org.sample.Accounts#read"), Run.GUARD_BEAN::toString);
    }

    @Test
    void aPublicMethodLeftUnguardedBesideGuardedSiblingsFailsTheSourceGoal() {
        assertEquals(1, Run.GUARDS.status(), Run.GUARDS::toString);
    }

    @Test
    void theOffenceNamesTheClassAndTheMethodItLeftUnguarded() {
        assertTrue(
            Run.GUARDS.matches(
                "Ledger guards other public methods with an authorization annotation and owing carries none"
            ),
            Run.GUARDS::toString
        );
    }

    @Test
    void aClassThatGuardsNoneOfThemIsPassedOver() {
        assertFalse(Run.GUARDS.matches("Unobliged guards other public methods"), Run.GUARDS::toString);
    }

    @Test
    void aRedirectBuiltFromAValueTheCallerSentFailsTheSourceGoal() {
        assertEquals(1, Run.REDIRECT.status(), Run.REDIRECT::toString);
    }

    @Test
    void theOffenceNamesTheValueTheTargetWasBuiltFrom() {
        assertTrue(Run.REDIRECT.matches("the whole of this redirect target is built from to"), Run.REDIRECT::toString);
    }

    @Test
    void aGuardNamingARoleNoEnumDeclaresFailsTheReactorGoal() {
        assertEquals(1, Run.ROLES.status(), Run.ROLES::toString);
    }

    @Test
    void theOffenceNamesTheRoleAndTheMissingEnum() {
        assertTrue(
            Run.ROLES.matches("names the role 'NOBODY'.*enum implementing GrantedAuthority"), Run.ROLES::toString
        );
    }

    /**
     * The builds every test reads, each of a copy of the spring consumer, run once, when the first test reaches
     * them. The context goal is asked about a guard naming a bean nothing declares, beside one the container can
     * evaluate, which must not be reported, so both halves are proven in one run. The source goal is asked about a
     * class guarding some of its public methods, beside one guarding none, and about a redirect built from a value
     * the caller sent, and the reactor goal about a role no enum declares.
     */
    private static final class Run {

        private static final Execution GUARD_BEAN = SpringBuildFixtures.copy("spring-guard-bean")
            .write(MAIN + "Reach.java", REACH).write(MAIN + "Guards.java", GUARDS_CONFIGURATION)
            .write(MAIN + "Ledgers.java", LEDGERS.replace(GUARD, "@raech.granted('ledger')"))
            .write(MAIN + "Accounts.java", ACCOUNTS).git(STAGE, EVERYTHING)
            .maven("spring_guard_bean", "clean", "test", "airness:spring-context");
        private static final Execution GUARDS = SpringBuildFixtures.copy("spring-guards")
            .write(MAIN + "Ledger.java", LEDGER).write(MAIN + "Unobliged.java", UNOBLIGED).git(STAGE, EVERYTHING)
            .maven("spring_guards", SOURCE_GOAL);
        private static final Execution REDIRECT = SpringBuildFixtures.copy("spring-redirect")
            .write(MAIN + "Onward.java", ONWARD).git(STAGE, EVERYTHING).maven("spring_redirect", SOURCE_GOAL);
        private static final Execution ROLES = SpringBuildFixtures.copy("spring-roles")
            .write(MAIN + "Guarded.java", GUARDED).git(STAGE, EVERYTHING)
            .maven("spring_roles", "airness:spring-reactor");
    }
}

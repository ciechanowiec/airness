package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.nio.file.Files;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringSignInTest {

    private static final String CLEAN = "clean";
    private static final String TEST = "test";
    private static final String CONTEXT = "airness:spring-context";
    private static final String STAGE = "add";
    private static final String EVERYTHING = "--all";

    // The identity provider client, with the comment that explains it, whose absence lets Spring Boot supply a
    // user-details service.
    private static final String IDENTITY_CLIENT
        = "(?s) {8}<!--\n {12}People sign in at an identity provider[.].*?</dependency>\n";

    private static final String PASSWORDS = """
        package org.sample;

        import eu.ciechanowiec.airness.Justification;
        import org.springframework.context.annotation.Bean;
        import org.springframework.context.annotation.Configuration;
        import org.springframework.security.crypto.factory.PasswordEncoderFactories;
        import org.springframework.security.crypto.password.PasswordEncoder;

        /**
         * Checks the passwords the application keeps, behind a justified suppression.
         */
        @Configuration(proxyBeanMethods = false)
        public final class Passwords {

            /**
             * Supplies the encoder every stored password is checked with.
             *
             * @return the encoder
             */
            @Bean
            @SuppressWarnings("AirnessSpringSignInIsDelegated")
            @Justification("the accounts predate the identity provider")
            PasswordEncoder encoder() {
                return PasswordEncoderFactories.createDelegatingPasswordEncoder();
            }
        }
        """;

    @Test
    void aPasswordEncoderInProductionCodeFailsTheCompile() {
        assertEquals(1, Run.SIGN_IN_CODE.status(), Run.SIGN_IN_CODE::toString);
    }

    @Test
    void theFindingNamesTheSignInRuleAtItsFile() {
        assertTrue(
            Run.SIGN_IN_CODE.matches("Passwords[.]java:.*AirnessSpringSignInIsDelegated"), Run.SIGN_IN_CODE::toString
        );
    }

    @Test
    void theChainSpringBootSuppliesFailsTheContextGoal() {
        assertEquals(1, Run.DEFAULT_CHAIN.status(), Run.DEFAULT_CHAIN::toString);
    }

    @Test
    void nativeSignInIsReportedUnderItsOwnHeadline() {
        assertTrue(
            Run.DEFAULT_CHAIN.matches("Spring applications signing people in against a password they check"),
            Run.DEFAULT_CHAIN::toString
        );
    }

    @Test
    void theSuppliedChainIsReportedForItsFormLogin() {
        assertTrue(Run.DEFAULT_CHAIN.matches("which formLogin adds"), Run.DEFAULT_CHAIN::toString);
    }

    @Test
    void theSuppliedChainIsReportedForItsHttpBasic() {
        assertTrue(Run.DEFAULT_CHAIN.matches("which httpBasic adds"), Run.DEFAULT_CHAIN::toString);
    }

    @Test
    void theRefusalNamesTheRepair() {
        assertTrue(Run.DEFAULT_CHAIN.matches("with oauth2Login from"), Run.DEFAULT_CHAIN::toString);
    }

    @Test
    void theUserDetailsServiceSpringBootSuppliesFailsTheContextGoal() {
        assertEquals(1, Run.IN_MEMORY_USERS.status(), Run.IN_MEMORY_USERS::toString);
    }

    @Test
    void theRefusalNamesTheUserDetailsServiceBean() {
        assertTrue(
            Run.IN_MEMORY_USERS.matches(
                "holds the user-details service [A-Za-z]+, which checks passwords the application keeps"
            ),
            Run.IN_MEMORY_USERS::toString
        );
    }

    /**
     * The builds every test reads, each of a copy of the spring consumer, run once, when the first test reaches
     * them: a password encoder in production code behind a justified suppression, the chain Spring Boot supplies
     * where the application declares none, and the user-details service it supplies where no identity provider
     * client is on the classpath.
     */
    private static final class Run {

        private static final Execution SIGN_IN_CODE = SpringBuildFixtures.copy("spring-sign-in-code")
            .write("src/main/java/org/sample/Passwords.java", PASSWORDS).git(STAGE, EVERYTHING)
            .maven("spring_sign_in_code", "compile");
        private static final Execution DEFAULT_CHAIN = withoutChain().git(STAGE, EVERYTHING)
            .maven("spring_default_chain", CLEAN, TEST, CONTEXT);
        private static final Execution IN_MEMORY_USERS = SpringBuildFixtures.copy("spring-in-memory-users")
            .edit("pom.xml", pom -> pom.replaceFirst(IDENTITY_CLIENT, "")).git(STAGE, EVERYTHING)
            .maven("spring_in_memory_users", CLEAN, TEST, CONTEXT);

        @SneakyThrows
        private static Consumer withoutChain() {
            Consumer consumer = SpringBuildFixtures.copy("spring-default-chain");
            Files.delete(consumer.directory().resolve("src/main/java/org/sample/Security.java"));
            return consumer;
        }
    }
}

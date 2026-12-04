package eu.ciechanowiec.airness.governance.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class SpringContextSignInTest {

    private static final String APPLICATION = """
        package sample;

        @SpringBootApplication(proxyBeanMethods = false)
        public final class Application {
        }
        """;

    @Test
    @SneakyThrows
    void reportsEveryWayAReadyRunSignsPeopleInNatively() {
        SpringContextCheck check = check(
            """
                sample.Application
                runtime\tsample.Application\tvirtual-threads=true\tweb=servlet
                native-sign-in\tsample.Application\tuser-details-service=inMemoryUserDetailsManager
                native-sign-in\tsample.Application\tform-login
                native-sign-in\tsample.Application\thttp-basic
                """
        );

        List<String> offences = Verdicts.offences(check.findings(), "signing people in against a password");

        assertEquals(3, offences.size(), "the user-details service, form login and HTTP Basic are each reported");
        assertTrue(
            offences.getFirst().contains("user-details service inMemoryUserDetailsManager"),
            "the offence names the bean"
        );
        assertTrue(offences.get(1).contains("formLogin"), "the offence names what adds the form");
        assertTrue(offences.get(2).contains("httpBasic"), "the offence names what adds HTTP Basic");
        assertTrue(
            offences.stream().allMatch(offence -> offence.contains("oauth2Login")),
            "every offence names the repair"
        );
    }

    @Test
    @SneakyThrows
    void passesOverNativeSignInOfTestConfigurationAndFactsItDoesNotKnow() {
        SpringContextCheck check = check(
            """
                sample.Application
                runtime\tsample.Application\tvirtual-threads=true\tweb=servlet
                native-sign-in\tsample.Application\tremember-me
                native-sign-in\tsample.Application
                sample.TestConfiguration
                native-sign-in\tsample.TestConfiguration\tform-login
                """
        );

        assertTrue(
            Verdicts.clean(check.findings()),
            "only a known fact about a run of the production application is judged"
        );
    }

    // The application and the evidence are written into a fresh repository, and the session is taken to have
    // started when the evidence was written, so the evidence is current.
    @SneakyThrows
    private static SpringContextCheck check(CharSequence recorded) {
        Path root = new GitFixture("spring-context-sign-in").root();
        Path source = root.resolve("src/main/java/sample/Application.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, APPLICATION);
        Path evidence = root.resolve("target/airness/spring-context.evidence");
        Files.createDirectories(evidence.getParent());
        Files.writeString(evidence, recorded);
        return new SpringContextCheck(
            root, List.of(root.resolve("src/main/java")), evidence, Files.getLastModifiedTime(evidence).toMillis()
        );
    }
}

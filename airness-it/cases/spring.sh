#!/usr/bin/env sh

# Writes the Spring Boot consumer fixture and commits it, naming its own assets execution so that two
# lanes building a copy each do not write the same log. The node and browser cases start from it.
build_spring_application() {
spring_fixture="$1"
mkdir -p "${spring_fixture}/src/main/java/org/sample" "${spring_fixture}/src/test/java/org/sample"
versioned "${spring_fixture}/pom.xml" <<'POM'
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>eu.ciechanowiec</groupId>
        <artifactId>airness-parent-spring-boot</artifactId>
        <version>@AIRNESS_VERSION@</version>
    </parent>

    <groupId>org.sample</groupId>
    <artifactId>spring-app</artifactId>
    <version>1.0.0</version>

    <properties>
        <airness.coverage.excluded.classes>org.sample.Application -- started only by the Spring Boot launcher</airness.coverage.excluded.classes>
        <airness.package.root>org.sample</airness.package.root>
    </properties>

    <dependencies>
        <!--
            Declared because the module is repackaged, which is what the model goal asks of a deployed
            application: without the actuator it publishes no liveness probe, no readiness probe and no
            metrics, and this fixture is the one consumer here that is actually started. It is written
            ahead of the starter below because the recipe set sorts a dependency list and this one has to
            arrive already sorted.
        -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-actuator</artifactId>
            <scope>compile</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-security</artifactId>
            <scope>compile</scope>
        </dependency>
        <!--
            People sign in at an identity provider. The client on the classpath is also what keeps Spring Boot
            from supplying a user-details service with a generated password, which the context goal refuses.
        -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-security-oauth2-client</artifactId>
            <scope>compile</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-webmvc</artifactId>
            <scope>compile</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
                <executions>
                    <execution>
                        <id>repackage-application</id>
                        <goals>
                            <goal>repackage</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
POM
own_metadata "${spring_fixture}/pom.xml" spring-app
cat > "${spring_fixture}/src/main/java/org/sample/package-info.java" <<'JAVA'
/**
 * A Spring Boot application built against the harness.
 */
@NullMarked
package org.sample;

import org.jspecify.annotations.NullMarked;
JAVA
cat > "${spring_fixture}/src/main/java/org/sample/Application.java" <<'JAVA'
package org.sample;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The entry point, which component scanning starts at.
 */
@SpringBootApplication(proxyBeanMethods = false)
public final class Application {

    /**
     * Starts the container.
     *
     * @param args the command line arguments
     */
    static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
JAVA
# The application declares its own chain, because the one Spring Boot supplies where it declares none signs
# people in with form login and HTTP Basic, which the context goal refuses. This one signs nobody in itself.
cat > "${spring_fixture}/src/main/java/org/sample/Security.java" <<'JAVA'
package org.sample;

import lombok.SneakyThrows;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * What this application asks of a caller.
 */
@Configuration(proxyBeanMethods = false)
public final class Security {

    /**
     * Builds the chain every request is decided by.
     *
     * @param http the chain under construction
     * @return the built chain
     */
    @Bean
    @SneakyThrows
    SecurityFilterChain chain(HttpSecurity http) {
        return http.authorizeHttpRequests(
            registry -> registry.requestMatchers("/error").permitAll()
                .anyRequest().authenticated()
        ).build();
    }
}
JAVA
cat > "${spring_fixture}/src/main/java/org/sample/Greetings.java" <<'JAVA'
package org.sample;

import org.springframework.stereotype.Component;

/**
 * The greeting the application answers with.
 */
@Component
public final class Greetings {

    private final String salutation;

    /**
     * Creates a greeting source.
     */
    public Greetings() {
        this.salutation = "hello";
    }

    /**
     * Greets one name.
     *
     * @param name the name to greet
     * @return the greeting
     */
    public String greet(String name) {
        return this.salutation + ", " + name;
    }
}
JAVA
cat > "${spring_fixture}/src/test/java/org/sample/GreetingsTest.java" <<'JAVA'
package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GreetingsTest {

    @Test
    void greetsTheNameItIsGiven() {
        assertEquals("hello, world", new Greetings().greet("world"), "the salutation precedes the name");
    }

    // Names a type of the web module while nothing in the production sources does. The artifact reaches
    // the compile classpath through the starter and cannot be declared at either scope, so the analyzer
    // has to read it the way it reads every other Spring artifact a starter carries.
    @Test
    void namesAWebTypeTheProductionCodeDoesNot() {
        assertTrue(HttpStatus.OK.is2xxSuccessful(), "a test may name a Spring type its module never declares");
    }
}
JAVA
# The application runs on virtual threads, which the startup evidence of every ready run is held to.
mkdir -p "${spring_fixture}/src/main/resources"
printf 'spring.threads.virtual.enabled=true\n' > "${spring_fixture}/src/main/resources/application.properties"
cat > "${spring_fixture}/AGENTS.md" <<'INSTRUCTIONS'
# Consumer instructions

Run the Maven verification before committing a change.
INSTRUCTIONS
git -C "${spring_fixture}" init --quiet
git -C "${spring_fixture}" config user.name Fixture
git -C "${spring_fixture}" config user.email fixture@example.invalid
prepare_maven "$2" spring "${spring_fixture}" --quiet airness:assets-sync
# No format step, deliberately, and the fixture verifies without one. That is the guard on the Java 25
# recipe set: spring-boot-starter-test carries Mockito transitively, and while the upstream migration
# wired Mockito's agent into surefire, every Spring Boot project failed its first build until it had
# accepted that wiring into its own project file. A format step here would absorb the same thing
# silently if it ever came back.
git -C "${spring_fixture}" add --all
git -C "${spring_fixture}" commit --quiet \
    --message 'test(it): create a Spring Boot consumer fixture' \
    --message 'The fixture carries one bean and one entry point, so a consumer build has something to report on.'
}

# Adds the composed context test the ready-application cases need. Separate from the fixture itself,
# because the case that proves unit tests alone are not startup evidence has to run before it exists.
build_spring_context_test() {
spring_fixture="$1"
# The marker is composed, so neither the test class nor the evidence goal has to name @SpringBootTest.
# Its classes member deliberately names the real production application: an explicit source that still
# performs the production component scan is valid, while the narrowed source case below is not.
cat > "${spring_fixture}/src/test/java/org/sample/ApplicationTest.java" <<'JAVA'
package org.sample;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestConstructor;

/**
 * Marks a test that starts the production application.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(
    classes = Application.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
public @interface ApplicationTest {
}
JAVA
cat > "${spring_fixture}/src/test/java/org/sample/ContextTest.java" <<'JAVA'
package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

@ApplicationTest
class ContextTest {

    private final Greetings greetings;

    ContextTest(Greetings greetings) {
        this.greetings = greetings;
    }

    @Test
    void startsTheProductionApplication() {
        assertEquals("hello, context", this.greetings.greet("context"), "the context supplies its component");
    }
}
JAVA
git -C "${spring_fixture}" add --all
git -C "${spring_fixture}" commit --quiet \
    --message 'test(it): prove the Spring application reaches ready'
}

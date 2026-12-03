#!/usr/bin/env sh

# Writes the Spring Boot consumer fixture and commits it, naming its own assets execution so that two
# lanes building a copy each do not write the same log. Two lanes need it: the spring cases assert
# against this fixture, and the streaming cases start from the same application plus a web module.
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

write_spring_web_module() {
    cat > "$1/src/main/java/org/sample/Orders.java" <<'JAVA'
package org.sample;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The orders the application publishes.
 */
@RestController
public final class Orders {

    /**
     * Answers with every order.
     *
     * @return the orders
     */
    @GetMapping("/api/orders")
    public String list() {
        return "[]";
    }
}
JAVA
    cat > "$1/src/main/java/org/sample/Failures.java" <<'JAVA'
package org.sample;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The answer every unhandled failure of this module is turned into.
 */
@RestControllerAdvice
public final class Failures {

    /**
     * Answers a failure without naming what it was.
     *
     * @return the answer
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<String> failed() {
        return ResponseEntity.internalServerError().body("failed");
    }
}
JAVA
    cat > "$1/src/main/java/org/sample/Security.java" <<JAVA
package org.sample;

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
     * @throws Exception when the chain cannot be built
     */
    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(
            registry -> registry.requestMatchers("$2").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated()
        ).build();
    }
}
JAVA
}

run_spring_cases() {
spring_app="${scratch}/spring-app"
build_spring_application "${spring_app}" spring_assets

run_maven spring_unit_missing spring "${spring_app}" clean verify
expect_exit spring_unit_missing 'spring: unit tests alone do not prove application startup' 1
expect_match spring_unit_missing 'spring: the missing current-run startup evidence is explicit' \
    'Spring application context not started by this build'
run_maven spring_missing_report_only spring "${spring_app}" \
    clean test airness:spring-context -Dairness.enforce=false
expect_exit spring_missing_report_only \
    'spring: missing startup evidence remains visible in report-only mode' 0
expect_match spring_missing_report_only \
    'spring: report-only still names the missing current-run evidence' \
    'Spring application context not started by this build'

build_spring_context_test "${spring_app}"

run_maven spring_verify spring "${spring_app}" clean verify
expect_exit spring_verify 'spring: a conforming Spring Boot application verifies' 0
expect_match spring_verify 'spring: the conforming lifecycle reaches a build verdict' 'BUILD SUCCESS'
expect_match spring_verify 'spring: every class of the application is reached from what production starts' \
    'airness:[^ ]+:unused-classes [(]airness-unused-classes[)]'

# A class an edit left behind, which only its old test still runs. The application declares no public interface,
# so being public keeps it no more than the test does.
spring_leftover="${scratch}/spring-leftover"
clone_tree "${spring_app}" "${spring_leftover}"
cat > "${spring_leftover}/src/main/java/org/sample/Leftover.java" <<'JAVA'
package org.sample;

/**
 * A greeting the application no longer answers with.
 */
public final class Leftover {

    /**
     * Greets one name.
     *
     * @param name the name to greet
     * @return the greeting
     */
    public String greet(String name) {
        return "hi " + name;
    }
}
JAVA
cat > "${spring_leftover}/src/test/java/org/sample/LeftoverTest.java" <<'JAVA'
package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LeftoverTest {

    @Test
    void greetsByName() {
        assertEquals("hi Ada", new Leftover().greet("Ada"));
    }
}
JAVA
run_maven spring_leftover spring "${spring_leftover}" clean verify
expect_exit spring_leftover 'spring: a production class only a test reaches fails' 1
expect_match spring_leftover 'spring: the failure names the class no production entry point reaches' \
    'org[.]sample[.]Leftover'
# The startup evidence must pass before the isolated source-formatting violation is reached.
spring_static_failure="${scratch}/spring-static-failure"
clone_tree "${spring_app}" "${spring_static_failure}"
perl -0pi -e 's/\n}\n$/\n\n}\n/' "${spring_static_failure}/src/test/java/org/sample/ContextTest.java"
expect_static_refusal "${spring_static_failure}" spring_checkstyle_order \
    'Empty lines before a closing brace are not allowed'

expect_no_match spring_verify 'spring: a Spring type only a test names is not reported as test only' \
    'Non-test scoped test only dependencies found'
# The model goal is bound rather than invoked, so this is where that binding is proven. Every other case
# runs a goal from the command line, which says nothing about the phase a consumer would meet it at, and
# this is the one consumer here that runs a whole lifecycle. It passing is the other half of the claim:
# the fixture declares the actuator a repackaged module has to, so the rule is satisfiable as well as real.
spring_verify_log="$(execution_log spring_verify)"
if grep -q 'airness-spring-model' "${spring_verify_log}"; then
    pass 'spring: the model goal runs from its validate binding rather than from a command line'
else
    fail 'spring: the model goal never ran in a full consumer build'
fi
if grep -qx 'org.sample.Application' "${spring_app}/target/airness/spring-context.evidence"; then
    pass 'spring: a composed context test records the production application source'
else
    fail 'spring: the ready production application left no exact runtime evidence'
fi

# A Spring Cloud starter is published the way a Boot one is: it declares no type of its own, so the
# dependency analysis reads it as unused unless the parent names Spring Cloud's starters beside Boot's.
# The gateway starter stands for them, because a Spring Cloud Gateway declares it and nothing else. It is
# declared with a scope and no version: the parent imports the release train beside the platform.
spring_cloud_starter="${scratch}/spring-cloud-starter"
clone_tree "${spring_app}" "${spring_cloud_starter}"
# Written after the test starter, so the list stays in the order the recipe set sorts it into.
spring_cloud_dependency='        <dependency>
            <groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-starter-gateway-server-webmvc</artifactId>
            <scope>compile</scope>
        </dependency>
'
SPRING_CLOUD_DEPENDENCY="${spring_cloud_dependency}" perl -0pi -e '
    s{(<artifactId>spring-boot-starter-test</artifactId>\n            <scope>test</scope>\n        </dependency>\n)}{$1$ENV{SPRING_CLOUD_DEPENDENCY}};
' "${spring_cloud_starter}/pom.xml"
git -C "${spring_cloud_starter}" add --all
run_maven spring_cloud_starter spring "${spring_cloud_starter}" \
    clean test-compile dependency:analyze-only@airness-analyze-dependencies
expect_exit spring_cloud_starter 'spring: a Spring Cloud starter resolves from the train the parent imports' 0
expect_no_match spring_cloud_starter 'spring: the dependency analysis reports no unused declaration' \
    'Unused declared dependencies found'

# The train is the parent's, as the platform is: a project importing one of its own would pin a train the
# parent's next Spring Boot move could leave unsupported, so the import is refused before anything resolves.
spring_cloud_own_train="${scratch}/spring-cloud-own-train"
clone_tree "${spring_cloud_starter}" "${spring_cloud_own_train}"
spring_cloud_bom='    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.springframework.cloud</groupId>
                <artifactId>spring-cloud-dependencies</artifactId>
                <version>2025.1.5</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

'
SPRING_CLOUD_BOM="${spring_cloud_bom}" perl -0pi -e '
    s{(    <dependencies>\n)}{$ENV{SPRING_CLOUD_BOM}$1};
' "${spring_cloud_own_train}/pom.xml"
git -C "${spring_cloud_own_train}" add --all
run_maven spring_cloud_own_train spring "${spring_cloud_own_train}" validate
expect_exit spring_cloud_own_train 'spring: a release train the project imports itself is refused' 1
expect_match spring_cloud_own_train 'spring: the refusal names the train the parent owns' \
    'Remove child declaration of org[.]springframework[.]cloud:spring-cloud-dependencies'

# Spring Session 4.1.1, which Spring Boot 4.1 manages, names a license in its Maven metadata other than the
# Apache License its archive ships, and the license check refused it. The platform the parent pins now
# manages a release whose metadata names the Apache License, so a project declaring the Redis store with a
# scope and no version passes the check without a correction of its own.
spring_session="${scratch}/spring-session"
clone_tree "${spring_app}" "${spring_session}"
spring_session_dependency='        <dependency>
            <groupId>org.springframework.session</groupId>
            <artifactId>spring-session-data-redis</artifactId>
            <scope>compile</scope>
        </dependency>
'
SPRING_SESSION_DEPENDENCY="${spring_session_dependency}" perl -0pi -e '
    s{(<artifactId>spring-boot-starter-test</artifactId>\n            <scope>test</scope>\n        </dependency>\n)}{$1$ENV{SPRING_SESSION_DEPENDENCY}};
' "${spring_session}/pom.xml"
git -C "${spring_session}" add --all
run_maven spring_session spring "${spring_session}" airness:license-metadata license:add-third-party
expect_exit spring_session 'spring: Spring Session from the managed platform passes the license check' 0
expect_no_match spring_session 'spring: no Spring Session artifact reports the Broadcom metadata license' \
    'Broadcom Foundation License'

run_repository_proxy_cases

# What a running application leaves open is only visible from the ready context, so these two cases are
# the only place the probe is exercised against a real container. The endpoints, the advice and the chain
# are added together because a module with controllers owes an advice, and the two consumers differ by
# one matcher: the one naming the pattern it opens, and the one opening a prefix it never reread.
spring_open_named="${scratch}/spring-open-named"
clone_tree "${spring_app}" "${spring_open_named}"
write_spring_web_module "${spring_open_named}" '/api/orders'
git -C "${spring_open_named}" add --all
# The goal is invoked after the test phase rather than reached through verify, because the
# fixture adds production classes that no consumer test covers and the coverage gate would stop the
# build before the evidence goal ran. Everything the rule needs is in place by then: the governance
# goals bound to process-classes have run, and the test phase has written the evidence this reads.
run_maven spring_open_named spring "${spring_open_named}" clean test airness:spring-context
expect_exit spring_open_named 'spring: an endpoint whose pattern the chain names passes the context goal' 0

run_request_map_cases

# The same application, opened by a prefix instead. Airness already refuses anyRequest().permitAll() and
# a "/**" matcher, so this is the spelling that survives every rule reading source: it admits an endpoint
# the project never named, and only the running container says so.
spring_open_prefix="${scratch}/spring-open-prefix"
clone_tree "${spring_app}" "${spring_open_prefix}"
write_spring_web_module "${spring_open_prefix}" '/api/**'
git -C "${spring_open_prefix}" add --all
run_maven spring_open_prefix spring "${spring_open_prefix}" clean test airness:spring-context
expect_exit spring_open_prefix 'spring: an endpoint only a prefix admits fails the context goal' 1
expect_match spring_open_prefix 'spring: the offence names the mapping the chain let through' \
    'GET /api/orders: the security chain let an unauthenticated request reach this mapping'
expect_match spring_open_prefix 'spring: the offence names the pattern the project would declare' \
    'requestMatchers\("/api/orders"\).permitAll\(\)'

# A path the module maps under two methods is the shape a matcher naming the pattern alone cannot
# declare. The line meant to open the post opens the get beside it, no rule reading a pattern sees the
# difference, and a collection posted to by a guest and read back by its owner is the ordinary way a
# project arrives here. The fixture adds the second mapping the two cases above never had.
write_spring_posted_order() {
    cat > "$1/src/main/java/org/sample/Placements.java" <<'JAVA'
package org.sample;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The orders this application takes.
 */
@RestController
public final class Placements {

    /**
     * Takes one order.
     *
     * @return what was taken
     */
    @PostMapping("/api/orders")
    public String place() {
        return "{}";
    }
}
JAVA
}
write_spring_method_chain() {
    cat > "$1/src/main/java/org/sample/Security.java" <<'JAVA'
package org.sample;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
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
     * @throws Exception when the chain cannot be built
     */
    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(
            registry -> registry.requestMatchers(HttpMethod.GET, "/api/orders").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/orders").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated()
        ).build();
    }
}
JAVA
}
spring_open_bare="${scratch}/spring-open-bare"
clone_tree "${spring_app}" "${spring_open_bare}"
write_spring_web_module "${spring_open_bare}" '/api/orders'
write_spring_posted_order "${spring_open_bare}"
git -C "${spring_open_bare}" add --all
run_maven spring_open_bare spring "${spring_open_bare}" clean test airness:spring-context
expect_exit spring_open_bare 'spring: a matcher naming no method over two mappings fails the context goal' 1
expect_match spring_open_bare 'spring: the offence names the mapping the matcher never read' \
    'POST /api/orders: the security chain let an unauthenticated request reach this mapping'
expect_match spring_open_bare 'spring: the offence names the matcher that would declare that method' \
    'requestMatchers\(HttpMethod.POST, "/api/orders"\).permitAll\(\)'

# The same two mappings, declared one matcher each. This is the repair the offence above names, and it
# is what keeps the rule from asking for something no project can write.
spring_open_methods="${scratch}/spring-open-methods"
clone_tree "${spring_app}" "${spring_open_methods}"
write_spring_web_module "${spring_open_methods}" '/api/orders'
write_spring_posted_order "${spring_open_methods}"
write_spring_method_chain "${spring_open_methods}"
git -C "${spring_open_methods}" add --all
run_maven spring_open_methods spring "${spring_open_methods}" clean test airness:spring-context
expect_exit spring_open_methods 'spring: a matcher per method over two mappings passes the context goal' 0

# Where an application draws its refusals is decided by the same chain and is visible from the same
# ready context. This fixture is the passing one above with the error address taken back out, which is
# what every chain looks like until somebody thinks of it: the endpoint it opens is answered, and every
# refusal it decides on is answered by a redirect to the sign-in form instead.
write_spring_refusing_chain() {
    cat > "$1/src/main/java/org/sample/Security.java" <<'JAVA'
package org.sample;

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
     * @throws Exception when the chain cannot be built
     */
    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(
            registry -> registry.requestMatchers("/api/orders").permitAll()
                .anyRequest().authenticated()
        ).build();
    }
}
JAVA
}
spring_refusals="${scratch}/spring-refusals"
clone_tree "${spring_app}" "${spring_refusals}"
write_spring_web_module "${spring_refusals}" '/api/orders'
write_spring_refusing_chain "${spring_refusals}"
git -C "${spring_refusals}" add --all
run_maven spring_refusals spring "${spring_refusals}" clean test airness:spring-context
expect_exit spring_refusals 'spring: a chain that refuses the error address fails the context goal' 1
expect_match spring_refusals 'spring: the offence names the dispatch a refusal arrives on' \
    'a second dispatch of the same request, to /error'
expect_match spring_refusals 'spring: the offence names the matcher that would draw the refusal' \
    'requestMatchers\("/error"\).permitAll\(\)'

# Reaching ready is not enough on its own. The source of that ready run must be the production
# application, so an explicit test-only configuration cannot stand in for the component scan.
spring_narrow="${scratch}/spring-narrow"
clone_tree "${spring_app}" "${spring_narrow}"
cat > "${spring_narrow}/src/test/java/org/sample/NarrowConfiguration.java" <<'JAVA'
package org.sample;

import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;

/**
 * A context deliberately narrower than the production application.
 */
@EnableAutoConfiguration
@TestConfiguration(proxyBeanMethods = false)
public final class NarrowConfiguration {

    /**
     * Identifies this deliberately narrow configuration.
     *
     * @return the configuration identity
     */
    public String identity() {
        return "narrow";
    }
}
JAVA
cat > "${spring_narrow}/src/test/java/org/sample/ContextTest.java" <<'JAVA'
package org.sample;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

class ContextTest {

    @Test
    void startsOnlyTheNarrowConfiguration() {
        SpringApplication application = new SpringApplication(NarrowConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext context = application.run()) {
            assertTrue(context.isActive(), "the narrow context reached ready");
        }
    }
}
JAVA
run_maven spring_narrow spring "${spring_narrow}" clean test airness:spring-context
expect_exit spring_narrow 'spring: a ready test-only context is not application evidence' 1
expect_match spring_narrow 'spring: narrowed evidence names the missing production source' \
    'contains no current run that reached ready with this production application'

# The ready run also says how the application executed its work, read from the environment it resolved. A
# run on platform threads is refused, and so is a profile that turns virtual threads off where no test runs.
spring_platform="${scratch}/spring-platform"
clone_tree "${spring_app}" "${spring_platform}"
rm "${spring_platform}/src/main/resources/application.properties"
run_maven spring_platform spring "${spring_platform}" clean test airness:spring-context
expect_exit spring_platform 'spring: a ready run on platform threads is refused' 1
expect_match spring_platform 'spring: the run on platform threads is reported under its own headline' \
    'Spring applications not running on virtual threads in a servlet context'
expect_match spring_platform 'spring: the refusal names the property that repairs it' \
    'spring[.]threads[.]virtual[.]enabled=true'
printf 'spring.threads.virtual.enabled=true\n' > "${spring_platform}/src/main/resources/application.properties"
printf 'spring.threads.virtual.enabled=false\n' \
    > "${spring_platform}/src/main/resources/application-production.properties"
run_maven spring_platform_profile spring "${spring_platform}" airness:spring-configuration
expect_exit spring_platform_profile 'spring: a profile turning virtual threads off is refused' 1
expect_match spring_platform_profile 'spring: the profile refusal names the file and the key' \
    'application-production[.]properties.*spring[.]threads[.]virtual[.]enabled'

# People sign in at an identity provider, never with a password the application checks. The compiler refuses
# a password encoder in production code, and admits no suppression for it.
spring_sign_in_code="${scratch}/spring-sign-in-code"
clone_tree "${spring_app}" "${spring_sign_in_code}"
cat > "${spring_sign_in_code}/src/main/java/org/sample/Passwords.java" <<'JAVA'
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
JAVA
git -C "${spring_sign_in_code}" add --all
run_maven spring_sign_in_code spring "${spring_sign_in_code}" compile
expect_exit spring_sign_in_code 'spring: a password encoder in production code fails the compile' 1
expect_match spring_sign_in_code 'spring: the finding names the sign-in rule at its file' \
    'Passwords[.]java:.*AirnessSpringSignInIsDelegated'

# What signs people in is also read from the ready context, because Spring Boot supplies it where no source
# states it. Without a chain of its own, the application is served one with form login and HTTP Basic.
spring_default_chain="${scratch}/spring-default-chain"
clone_tree "${spring_app}" "${spring_default_chain}"
rm "${spring_default_chain}/src/main/java/org/sample/Security.java"
git -C "${spring_default_chain}" add --all
run_maven spring_default_chain spring "${spring_default_chain}" clean test airness:spring-context
expect_exit spring_default_chain 'spring: the chain Spring Boot supplies fails the context goal' 1
expect_match spring_default_chain 'spring: native sign-in is reported under its own headline' \
    'Spring applications signing people in against a password they check'
expect_match spring_default_chain 'spring: the supplied chain is reported for its form login' 'which formLogin adds'
expect_match spring_default_chain 'spring: the supplied chain is reported for its HTTP Basic' 'which httpBasic adds'
expect_match spring_default_chain 'spring: the refusal names the repair' 'with oauth2Login from'

# Without an identity provider client on its classpath, the application is given a user-details service
# holding a user whose password Spring Boot prints at startup.
spring_in_memory_users="${scratch}/spring-in-memory-users"
clone_tree "${spring_app}" "${spring_in_memory_users}"
perl -0pi -e 's{        <!--\n            People sign in at an identity provider[.].*?</dependency>\n}{}s' \
    "${spring_in_memory_users}/pom.xml"
git -C "${spring_in_memory_users}" add --all
run_maven spring_in_memory_users spring "${spring_in_memory_users}" clean test airness:spring-context
expect_exit spring_in_memory_users 'spring: the user-details service Spring Boot supplies fails the context goal' 1
expect_match spring_in_memory_users 'spring: the refusal names the user-details service bean' \
    'holds the user-details service [A-Za-z]+, which checks passwords the application keeps'

# A guard delegating to a bean is a string until a caller arrives, and the name inside it is resolved
# against the beans the container assembled out of this module and every auto-configuration on its
# classpath. No source states that set, so this case puts the question to the ready context. It is the
# wiring case of the family, and it carries a guard that resolves beside the one that does not, so both
# halves are proven in one run. The method the bean does not answer to is a variant of the same rule, and
# SpringGuardBeansTest and SpringGuardBeanRulesTest decide it in process.
write_spring_guard_module() {
    cat > "$1/src/main/java/org/sample/Reach.java" <<'JAVA'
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
JAVA
    cat > "$1/src/main/java/org/sample/Guards.java" <<'JAVA'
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
JAVA
    cat > "$1/src/main/java/org/sample/Ledgers.java" <<JAVA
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
    @PreAuthorize("$2")
    public String read(String reference) {
        return reference;
    }
}
JAVA
}

# The bean name misspelled. It parses, it compiles, and it is resolved only when somebody arrives, so
# the guard raises instead of deciding and the method behind it answers nobody rather than refusing them.
spring_guard_bean="${scratch}/spring-guard-bean"
clone_tree "${spring_app}" "${spring_guard_bean}"
write_spring_guard_module "${spring_guard_bean}" "@raech.granted('ledger')"
# Beside the misspelled guard, one the container can evaluate, which must not be reported. That keeps the
# shape that matters most proven end to end: a probe reading the context too early, or a bean lookup that
# breaks under component scanning, would report this guard too, while the failing half alone still passed.
cat > "${spring_guard_bean}/src/main/java/org/sample/Accounts.java" <<'JAVA'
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
JAVA
git -C "${spring_guard_bean}" add --all
run_maven spring_guard_bean spring "${spring_guard_bean}" clean test airness:spring-context
expect_exit spring_guard_bean 'spring: a guard naming a bean nothing declares fails the context goal' 1
expect_match spring_guard_bean 'spring: the offence names the bean and the method that asked for it' \
    'org.sample.Ledgers#read: the security expression calls @raech'
expect_match spring_guard_bean 'spring: the offence says what the guard does instead of deciding' \
    'declares no bean under that name'
expect_no_match spring_guard_bean 'spring: a guard the container can evaluate is not reported' \
    'org.sample.Accounts#read'

# A class that guards some of its public methods has taken on the obligation, so one added beside them
# and left unannotated is reached by every caller the container admits. The class that guards none of
# them is passed over in the same run, which is what keeps the rule off a bean nobody guarded.
spring_guards="${scratch}/spring-guards"
clone_tree "${spring_app}" "${spring_guards}"
cat > "${spring_guards}/src/main/java/org/sample/Ledger.java" <<'JAVA'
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
JAVA
cat > "${spring_guards}/src/main/java/org/sample/Unobliged.java" <<'JAVA'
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
JAVA
git -C "${spring_guards}" add --all
run_maven spring_guards spring "${spring_guards}" airness:spring-source
expect_exit spring_guards 'spring: a public method left unguarded beside guarded siblings fails the source goal' 1
expect_match spring_guards 'spring: the offence names the class and the method it left unguarded' \
    'Ledger guards other public methods with an authorization annotation and owing carries none'
expect_no_match spring_guards 'spring: a class that guards none of them is passed over' \
    'Unobliged guards other public methods'

# The whole of a redirect target taken from a value the request carried is an address the caller chose,
# and the sign-in the reader passed on the way is what makes it read as the next step of the flow.
spring_redirect="${scratch}/spring-redirect"
clone_tree "${spring_app}" "${spring_redirect}"
cat > "${spring_redirect}/src/main/java/org/sample/Onward.java" <<'JAVA'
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
JAVA
git -C "${spring_redirect}" add --all
run_maven spring_redirect spring "${spring_redirect}" airness:spring-source
expect_exit spring_redirect 'spring: a redirect built from a value the caller sent fails the source goal' 1
expect_match spring_redirect 'spring: the offence names the value the target was built from' \
    'the whole of this redirect target is built from to'

# A role named in a guard is a string the engine compares with what a caller holds, and one no enum
# declares is granted to nobody. The build refuses it rather than waiting for the request that finds out.
spring_roles="${scratch}/spring-roles"
clone_tree "${spring_app}" "${spring_roles}"
cat > "${spring_roles}/src/main/java/org/sample/Guarded.java" <<'JAVA'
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
JAVA
git -C "${spring_roles}" add --all
run_maven spring_roles spring "${spring_roles}" airness:spring-reactor
expect_exit spring_roles 'spring: a guard naming a role no enum declares fails the reactor goal' 1
expect_match spring_roles 'spring: the offence names the role and the missing enum' \
    "names the role 'NOBODY'.*enum implementing GrantedAuthority"

# The test profile satisfies a placeholder in every test, so a key it alone declares ships missing.
spring_placeholder="${scratch}/spring-placeholder"
clone_tree "${spring_app}" "${spring_placeholder}"
mkdir -p "${spring_placeholder}/src/main/resources"
cat > "${spring_placeholder}/src/main/resources/application.yml" <<'YAML'
example:
  zone: UTC
YAML
cat > "${spring_placeholder}/src/main/java/org/sample/Clock.java" <<'JAVA'
package org.sample;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * A component reading one key the base file declares and one it does not.
 */
@Component
public class Clock {

    private final String zone;
    private final String greeting;

    /**
     * Reads the keys.
     *
     * @param zone     the zone the base file declares
     * @param greeting the greeting nothing declares
     */
    public Clock(@Value("${example.zone}") String zone, @Value("${example.greeting}") String greeting) {
        this.zone = zone;
        this.greeting = greeting;
    }
}
JAVA
git -C "${spring_placeholder}" add --all
run_maven spring_placeholder spring "${spring_placeholder}" airness:spring-configuration
expect_exit spring_placeholder \
    'spring: a placeholder the base configuration does not declare fails the configuration goal' 1
expect_match spring_placeholder 'spring: the offence names the undeclared key alone' \
    'Clock.java: line 21: the placeholder reads example.greeting'

# A controller fragment view uses the same explicit argument list as a call in markup. The template
# and fragment both exist here, so only comparing the written list with the declaration finds the
# defect before the first request renders it.
spring_view_arguments="${scratch}/spring-view-arguments"
clone_tree "${spring_app}" "${spring_view_arguments}"
mkdir -p "${spring_view_arguments}/src/main/resources/templates/row"
cat > "${spring_view_arguments}/src/main/java/org/sample/Rows.java" <<'JAVA'
package org.sample;

import org.springframework.stereotype.Controller;

/**
 * Rows drawn through one fragment view.
 */
@Controller
public final class Rows {

    private static final String FRAGMENT = "row/list :: rows('one', 'two')";

    /**
     * Answers the rows fragment with an argument list too long for it.
     *
     * @return the fragment view name
     */
    @org.springframework.web.bind.annotation.GetMapping("/rows")
    public String rows() {
        return FRAGMENT;
    }
}
JAVA
cat > "${spring_view_arguments}/src/main/java/org/sample/Failures.java" <<'JAVA'
package org.sample;

import org.springframework.web.bind.annotation.ControllerAdvice;

/**
 * The failure boundary of the controller fixture.
 */
@ControllerAdvice
public final class Failures {
}
JAVA
cat > "${spring_view_arguments}/src/main/resources/templates/row/list.html" <<'HTML'
<!DOCTYPE html>
<html lang="en" xmlns:th="http://www.thymeleaf.org">
<body>
<div th:fragment="rows(value)">
    <span th:text="${value}">Value</span>
</div>
</body>
</html>
HTML
git -C "${spring_view_arguments}" add --all
run_maven spring_view_arguments spring "${spring_view_arguments}" airness:spring-module
expect_exit spring_view_arguments \
    'spring: an explicit controller fragment argument mismatch fails the module goal' 1
expect_match spring_view_arguments \
    'spring: the fragment view finding names both argument counts' \
    'Rows.java.*hands 2 argument[(]s[)].*declared to take 1'

# Both HTML and response-body methods can live in one controller. Missing views in that controller
# and in exception advice must each fail, while supplying the templates makes the same consumer pass.
spring_view_handlers="${scratch}/spring-view-handlers"
clone_tree "${spring_app}" "${spring_view_handlers}"
cat > "${spring_view_handlers}/src/main/java/org/sample/Pages.java" <<'JAVA'
package org.sample;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
public final class Pages {

    private static final String PAGE = "room/list";
    private static final String CONTENT = "payload";

    @GetMapping("/rooms")
    public String page() {
        return PAGE;
    }

    @ResponseBody
    @GetMapping("/content")
    public String content() {
        return CONTENT;
    }
}
JAVA
cat > "${spring_view_handlers}/src/main/java/org/sample/Failures.java" <<'JAVA'
package org.sample;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
public final class Failures {

    private static final String PAGE = "room/failure";

    @ExceptionHandler(IllegalArgumentException.class)
    public String failure() {
        return PAGE;
    }
}
JAVA
git -C "${spring_view_handlers}" add --all
run_maven spring_view_handlers spring "${spring_view_handlers}" airness:spring-module
expect_exit spring_view_handlers 'spring: mixed controllers and HTML advice cannot hide missing views' 1
expect_match spring_view_handlers 'spring: the missing controller view names its return line' \
    'Pages.java: line 15: the view name room/list'
expect_match spring_view_handlers 'spring: the missing advice view names its return line' \
    'Failures.java: line 13: the view name room/failure'
mkdir -p "${spring_view_handlers}/src/main/resources/templates/room"
for page in list failure; do
    cat > "${spring_view_handlers}/src/main/resources/templates/room/${page}.html" <<'HTML'
<!DOCTYPE html>
<html lang="en"><body><p>Room</p></body></html>
HTML
done
git -C "${spring_view_handlers}" add --all
run_maven spring_view_handlers_repaired spring "${spring_view_handlers}" airness:spring-module
expect_exit spring_view_handlers_repaired 'spring: supplying both templates repairs the same consumer' 0

# Both components compile and every source analyzer accepts them. The production context is the one
# authority on the collision, and its own diagnostic names the derived bean name and both definitions.
spring_collision="${scratch}/spring-collision"
clone_tree "${spring_app}" "${spring_collision}"
mkdir -p "${spring_collision}/src/main/java/org/sample/one" \
    "${spring_collision}/src/main/java/org/sample/two"
for feature in one two; do
    cat > "${spring_collision}/src/main/java/org/sample/${feature}/package-info.java" <<'JAVA'
/**
 * A feature contributing one component to the collision fixture.
 */
@NullMarked
package org.sample.FEATURE;

import org.jspecify.annotations.NullMarked;
JAVA
    sed -i.bak "s/FEATURE/${feature}/" \
        "${spring_collision}/src/main/java/org/sample/${feature}/package-info.java"
    rm "${spring_collision}/src/main/java/org/sample/${feature}/package-info.java.bak"
    cat > "${spring_collision}/src/main/java/org/sample/${feature}/Numbering.java" <<'JAVA'
package org.sample.FEATURE;

import org.springframework.stereotype.Component;

/**
 * A component whose simple name collides with the other feature's component.
 */
@Component
public final class Numbering {
}
JAVA
    sed -i.bak "s/FEATURE/${feature}/" \
        "${spring_collision}/src/main/java/org/sample/${feature}/Numbering.java"
    rm "${spring_collision}/src/main/java/org/sample/${feature}/Numbering.java.bak"
done
run_maven spring_collision spring "${spring_collision}" clean test
expect_exit spring_collision 'spring: colliding component names fail the real context test' 1
expect_match spring_collision 'spring: the real context names both colliding bean definitions' \
    "ConflictingBeanDefinitionException.*bean name 'numbering'"

spring_jar="${spring_app}/target/spring-app-1.0.0.jar"
if unzip -l "${spring_jar}" 2>/dev/null | grep -q 'jspecify'; then
    pass 'spring: the repackaged archive carries the annotations the container reads'
else
    fail 'spring: the repackaged archive omits the annotations the container reads'
fi
if unzip -l "${spring_jar}" 2>/dev/null | grep -q 'airness-spring-evidence'; then
    fail 'spring: test-only context evidence leaked into the application archive'
else
    pass 'spring: context evidence stays out of the application archive'
fi
spring_run="${scratch}/spring-app-run.log"
spring_started="$(date +%s)"
java -jar "${spring_jar}" --server.port=0 --spring.main.banner-mode=off > "${spring_run}" 2>&1 &
spring_pid=$!
spring_waited=0
while [ "${spring_waited}" -lt 90 ]; do
    if grep -qE 'Started Application|Application run failed' "${spring_run}" 2>/dev/null; then
        break
    fi
    sleep 1
    spring_waited=$((spring_waited + 1))
done
kill "${spring_pid}" 2>/dev/null || true
wait "${spring_pid}" 2>/dev/null || true
spring_seconds="$(($(date +%s) - spring_started))"
physical_executions=$((physical_executions + 1))
if grep -q 'Started Application' "${spring_run}"; then
    record_timing "${spring_seconds}" spring spring_application 0 application java -jar "${spring_jar}"
    pass 'spring: the repackaged archive starts from a package-private main'
else
    record_timing "${spring_seconds}" spring spring_application 1 application java -jar "${spring_jar}"
    fail 'spring: the repackaged archive did not start'
    excerpt_log "${spring_run}" >&2
fi

}

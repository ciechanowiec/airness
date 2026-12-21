package eu.ciechanowiec.airness.it;

import lombok.experimental.UtilityClass;

/**
 * The Spring Boot consumer: an application with one component, its own security chain and one entry point, which
 * every case that needs a started Spring application builds a copy of, then gives the composed context test that
 * starts it, and a web module behind that chain when the case needs one.
 */
@UtilityClass
public final class SpringFixtures {

    private static final String MAIN = "src/main/java/org/sample/";
    private static final String TEST = "src/test/java/org/sample/";
    private static final String OPENED = "@OPENED@";

    private static final String POM = """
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
                <airness.coverage.excluded.classes>org.sample.Application -- started only by the Spring Boot \
        launcher</airness.coverage.excluded.classes>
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
        """;

    private static final String PACKAGE = """
        /**
         * A Spring Boot application built against the harness.
         */
        @NullMarked
        package org.sample;

        import org.jspecify.annotations.NullMarked;
        """;

    private static final String APPLICATION = """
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
        """;

    private static final String SECURITY = """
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
        """;

    private static final String GREETINGS = """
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
        """;

    private static final String GREETINGS_TEST = """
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
        """;

    private static final String INSTRUCTIONS = """
        # Consumer instructions

        Run the Maven verification before committing a change.
        """;

    private static final String APPLICATION_TEST = """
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
        """;

    private static final String CONTEXT_TEST = """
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
        """;

    private static final String ORDERS = """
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
        """;

    private static final String FAILURES = """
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
        """;

    private static final String OPENED_SECURITY = """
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
                    registry -> registry.requestMatchers("@OPENED@").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated()
                ).build();
            }
        }
        """;

    /**
     * Writes the Spring Boot consumer and commits it. The managed files are synchronized and nothing is formatted,
     * deliberately: spring-boot-starter-test carries Mockito transitively, and a format step would silently absorb
     * a recipe that rewired its agent into the project file, which every Spring Boot project would then meet on its
     * first build.
     *
     * @param name   the name of its directory, unique within the run
     * @param assets the execution id of its assets synchronization, unique within the run
     * @return the committed application, without a test that starts it
     */
    public static Consumer application(String name, String assets) {
        Consumer application = Consumer.empty(name)
            .write("pom.xml", PomEdits.ownMetadata(POM, "spring-app"))
            .write(MAIN + "package-info.java", PACKAGE)
            .write(MAIN + "Application.java", APPLICATION)
            .write(MAIN + "Security.java", SECURITY)
            .write(MAIN + "Greetings.java", GREETINGS)
            .write(TEST + "GreetingsTest.java", GREETINGS_TEST)
            .write("src/main/resources/application.properties", "spring.threads.virtual.enabled=true\n")
            .write("AGENTS.md", INSTRUCTIONS)
            .initialize();
        return application.prepare(assets, "--quiet", "airness:assets-sync").commit(
            "test(it): create a Spring Boot consumer fixture",
            "The fixture carries one bean and one entry point, so a consumer build has something to report on."
        );
    }

    /**
     * Adds the composed context test that starts the production application, and commits it. Its marker is
     * composed, so neither the test class nor the evidence goal names {@code @SpringBootTest}, and it names the
     * production application as its source, which still performs the production component scan.
     *
     * @param application the application {@link #application(String, String)} wrote
     * @return the application
     */
    public static Consumer contextTest(Consumer application) {
        return application.write(TEST + "ApplicationTest.java", APPLICATION_TEST)
            .write(TEST + "ContextTest.java", CONTEXT_TEST)
            .commit("test(it): prove the Spring application reaches ready");
    }

    /**
     * Adds an endpoint, the advice a module with controllers owes, and a chain that opens one pattern to
     * unauthenticated requests beside the error address. Nothing is staged.
     *
     * @param application the application {@link #application(String, String)} wrote
     * @param opened      the pattern the chain opens
     * @return the application
     */
    public static Consumer webModule(Consumer application, String opened) {
        return application.write(MAIN + "Orders.java", ORDERS).write(MAIN + "Failures.java", FAILURES)
            .write(MAIN + "Security.java", OPENED_SECURITY.replace(OPENED, opened));
    }
}

package eu.ciechanowiec.airness.it.browser;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.SpringFixtures;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * A Spring MVC and Thymeleaf application swept by the same installed browser harness a Node application is. Its
 * frontend tooling project is the module itself: a package.json beside the pom, holding only the stylesheet the
 * application serves, whose serve script launches the artifact the sweeping invocation packaged. People sign in at
 * an identity provider through OpenID Connect, which a stand-in provider of the run answers once the module holds a
 * sign-in setup.
 */
@UtilityClass
final class JavaWebFixtures {

    private static final int ANY_PORT = 0;
    private static final String POM = "pom.xml";
    private static final String SERVER = "@SERVER_PORT@";
    private static final String PROVIDER = "@PROVIDER_PORT@";

    private static final String SECURITY = """
                    <artifactId>spring-boot-starter-security-oauth2-client</artifactId>
                    <scope>compile</scope>
                </dependency>
        """;

    private static final String THYMELEAF = """
                <dependency>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-thymeleaf</artifactId>
                    <scope>compile</scope>
                </dependency>
        """;

    private static final String NODE_PROJECTS = """
        <airness.node.projects>.</airness.node.projects>
                <airness.package.root>""";

    // The application validates the ID tokens of its identity provider, which it would read as long expired at the
    // fixed instant, so the sweep serves it on the real clock.
    private static final String PACKAGE = """
        {
          "name": "java-web",
          "private": true,
          "license": "LicenseRef-Proprietary",
          "scripts": {
            "serve": "\\"$JAVA_HOME/bin/java\\" -jar \\"$AIRNESS_APPLICATION_ARTIFACT\\" --server.port=$PORT \
        --fixture.identity-provider=http://127.0.0.1:@PROVIDER_PORT@"
          },
          "devDependencies": {
            "@airness/node": "@AIRNESS_VERSION@",
            "@playwright/test": "1.66.1",
            "@types/node": "26.6.12"
          },
          "airness": {
            "clock": "real",
            "serve": "serve",
            "serverUrl": "http://127.0.0.1:@SERVER_PORT@"
          }
        }
        """;

    /**
     * The application, written, formatted and committed once per run.
     *
     * @return the committed application
     */
    static Consumer application() {
        return Application.CONSUMER;
    }

    /**
     * The port the package.json declares the application served on.
     *
     * @return the port
     */
    static int serverPort() {
        return Application.SERVER_PORT;
    }

    /**
     * The port the serve script names as the identity provider's, which the stand-in provider serves.
     *
     * @return the port
     */
    static int providerPort() {
        return Application.PROVIDER_PORT;
    }

    /**
     * The application, built once, when the first case reaches it.
     */
    private static final class Application {

        private static final int SERVER_PORT = freePort();
        private static final int PROVIDER_PORT = freePort();
        private static final Consumer CONSUMER = built();

        @SneakyThrows
        private static Consumer built() {
            String manifest = PACKAGE.replace(SERVER, String.valueOf(SERVER_PORT))
                .replace(PROVIDER, String.valueOf(PROVIDER_PORT));
            Consumer application = SpringFixtures.contextTest(SpringFixtures.application("java-web", "java_web_assets"))
                .edit(POM, Application::withThymeleaf)
                .copyFrom(Harness.fixture("java-web/application"), ".")
                .write("package.json", manifest)
                .copyFrom(Harness.fixture("node-next/pnpm-workspace.yaml"), "pnpm-workspace.yaml");
            NpmRegistry.shared().install(application);
            application.prepare("java_web_sync", "--quiet", "airness:assets-sync")
                .prepare("java_web_format", "--quiet", "process-resources", "-Pformat", "-Dairness.enforce=false");
            return application.delete("target").commit(
                "test(it): serve a Thymeleaf application to the browser sweep",
                "The tooling project holds only the stylesheet and launches the packaged artifact."
            );
        }

        // The Thymeleaf starter follows the OAuth2 client, and the module itself becomes its own node project.
        private static String withThymeleaf(String pom) {
            if (!pom.contains(SECURITY)) {
                throw new IllegalStateException("the Spring fixture no longer declares the OAuth2 client:\n" + pom);
            }
            String added = ConsumerSteps.replaceFirst(pom, SECURITY, SECURITY + THYMELEAF);
            return ConsumerSteps.replaceFirst(added, "<airness.package.root>", NODE_PROJECTS);
        }

        @SneakyThrows
        private static int freePort() {
            try (ServerSocket socket = new ServerSocket()) {
                socket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), ANY_PORT));
                return socket.getLocalPort();
            }
        }
    }
}

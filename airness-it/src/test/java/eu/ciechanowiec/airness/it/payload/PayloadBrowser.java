package eu.ciechanowiec.airness.it.payload;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Findings;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.JsonText;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The real admin view and access-boundary check. A copy of the conforming site runs against a PostgreSQL container
 * bound to a random loopback port, which is always removed. Payload generates the initial schema and applies it, seeds
 * its users, and the Extended browser gates then scan the planted custom view and run the access-boundary spec, as a
 * stranger and as the account the fixture signs in by the Authorization header. A second build of the same copy, whose
 * posts any signed-in account may update and whose account signs in by a cookie, must fail on that grant, and a third,
 * without a page behind a sign-in and with an Authorization header that names no account, must fail on that sign-in
 * alone instead of passing for an account without permissions.
 *
 * <p>A step that fails fails the check rather than the case that reaches it, so the cases after it still run, as the
 * check's own subshell kept its failure to itself.
 */
@UtilityClass
final class PayloadBrowser {

    private static final String ID = "payload_browser";
    private static final String UNDECLARED_ID = "payload_browser_undeclared_grant";
    private static final String BROKEN_ID = "payload_browser_broken_sign_in";
    private static final String FIXTURE = "fixture";
    private static final String IMAGE
        = "postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5";
    // Waits for the database to accept connections for up to a minute, asking once a second.
    private static final String READINESS_SECONDS = "60";
    private static final String READY = "until pg_isready --host=127.0.0.1 --username=fixture --dbname=fixture"
        + " > /dev/null 2>&1; do sleep 1; done";
    private static final Pattern OPEN_ROUTES = Pattern.compile("(\"unprivilegedRoutes\": )\\[[^]]*]");
    private static final Pattern LOOPBACK = Pattern.compile("^127[.]0[.]0[.]1:(.*)$");
    // Copies the site but its installed dependencies, its build output and its history, keeping every link a link.
    private static final String COPY = "(cd \"$1\" && tar --exclude=node_modules --exclude=target --exclude=.git"
        + " -cf - .) | (cd \"$2\" && tar -xf -)";

    // Payload dynamically imports generated migrations outside its scoped tsImport call. Its own TypeScript loader is
    // registered globally, so Node does not read those generated type imports as runtime exports.
    private static final String TSX_LOADER = """
        import { createRequire } from 'node:module'
        const payload = createRequire(import.meta.resolve('payload'))
        console.log(payload.resolve('tsx/esm'))
        """;

    private static final String UNPRIVILEGED_ROUTES = """
        [{"pattern": "/account", "reason": "every account opens its own page"}]
        """;

    /**
     * The check, run once, when the first case reaches it: the build of the browser gates, or the step that failed
     * before it.
     *
     * @return the finished check, which exits with 0 when it passes
     */
    static Execution result() {
        return Check.RUNS.conforming();
    }

    /**
     * The build of the browser gates over the copy whose posts any signed-in account may update, which no list
     * declares.
     *
     * @return the finished build, or the step that failed before it
     */
    static Execution undeclaredGrant() {
        return Check.RUNS.undeclaredGrant();
    }

    /**
     * The build of the browser gates over the copy that signs in by an Authorization header alone, which names no
     * account.
     *
     * @return the finished build, or the step that failed before it
     */
    static Execution brokenSignIn() {
        return Check.RUNS.brokenSignIn();
    }

    /**
     * The conforming site, once the check that copies it is over.
     *
     * @return the site
     */
    static Consumer checkedSite() {
        return Check.SITE;
    }

    private record Runs(Execution conforming, Execution undeclaredGrant, Execution brokenSignIn) {
    }

    private static final class Check {

        private static final Runs RUNS = checked(PayloadFixtures.site());
        private static final Consumer SITE = PayloadFixtures.site();

        private static Runs checked(Consumer site) {
            String suffix = Harness.scratch().getFileName().toString();
            String container = "airness-it-payload-postgres-" + suffix.substring(suffix.lastIndexOf('-') + 1);
            try {
                return browsed(site, container);
            } catch (IOException exception) {
                Execution failed = new Execution(ID, 1, exception.toString().lines().toList(), Findings.NONE);
                return new Runs(failed, failed, failed);
            } finally {
                Execution.run(
                    "payload_browser_removal", Harness.scratch(), Map.of(),
                    List.of("docker", "rm", "--force", "--volumes", container)
                );
            }
        }

        private static Runs browsed(Consumer site, String container) throws IOException {
            Map<String, String> environment = Map.of(
                "PAYLOAD_SECRET", PayloadFixtures.placeholders().get("PAYLOAD_SECRET"),
                "DATABASE_URL", database(container)
            );
            Consumer browser = copied(site);
            migrated(browser, environment);
            browser.git("init", "--quiet", "--initial-branch=main").git("config", "user.name", "Fixture")
                .git("config", "user.email", "fixture@example.invalid").commit(
                    "test(payload): prepare the real admin browser fixture",
                    "The fixture scans a custom view and checks the access of a stranger and of a signed-in account."
                );
            Execution conforming = gates(ID, browser, environment);
            browser.copyFrom(Harness.fixture("payload/browser-defects"), ".").commit(
                "test(payload): let any signed-in account update a post",
                "The access-boundary check must refuse the grant, which no list of the fixture declares."
            );
            Execution undeclaredGrant = gates(UNDECLARED_ID, browser, environment);
            browser.copyFrom(Harness.fixture("payload/browser-broken-sign-in"), ".")
                .delete("tests/e2e/sign-in.setup.ts").delete("src/app/(site)/account")
                .edit("package.json", manifest -> OPEN_ROUTES.matcher(manifest).replaceFirst("$1[]"))
                .edit("src/collections/Posts.ts", posts -> posts.replace(" (for editors)", "")).commit(
                    "test(payload): sign the only account in by a header that names nobody",
                    "The access-boundary check must refuse to judge a stranger in place of the account."
                );
            return new Runs(conforming, undeclaredGrant, gates(BROKEN_ID, browser, environment));
        }

        private static Execution gates(String id, Consumer browser, Map<String, String> environment) {
            return browser.maven(
                id, environment, "-Pextended", "airness:node-gate@node-gate-admin-views",
                "airness:node-gate@node-gate-build", "airness:node-gate@node-gate-e2e"
            );
        }

        // Starts the database, waits until it accepts connections and names its address.
        private static String database(String container) throws IOException {
            Execution.require(
                "payload_browser_database", Harness.scratch(), List.of(
                    "docker", "run", "--detach", "--name", container, "--publish", "127.0.0.1::5432", "--env",
                    "POSTGRES_USER=fixture", "--env", "POSTGRES_PASSWORD=fixture", "--env", "POSTGRES_DB=fixture", IMAGE
                )
            );
            Execution ready = Execution.run(
                "payload_browser_readiness", Harness.scratch(), Map.of(),
                List.of("docker", "exec", container, "timeout", READINESS_SECONDS, "sh", "-c", READY)
            );
            if (ready.status() != 0) {
                Execution logs = Execution.run(
                    "payload_browser_database_log", Harness.scratch(), Map.of(), List.of("docker", "logs", container)
                );
                throw failure("the database did not start", logs);
            }
            Execution port = Execution.run(
                "payload_browser_port", Harness.scratch(), Map.of(), List.of("docker", "port", container, "5432/tcp")
            );
            String published = port.lines().stream().map(LOOPBACK::matcher).filter(Matcher::matches)
                .map(matched -> matched.group(1)).findFirst()
                .orElseThrow(() -> failure("the database publishes no loopback port", port));
            return "postgres://" + FIXTURE + ":" + FIXTURE + "@127.0.0.1:" + published + "/" + FIXTURE;
        }

        // A copy of the conforming site that shares its installed dependencies, with the custom view, the browser
        // migrations and a free port of its own.
        @SneakyThrows
        private static Consumer copied(Consumer site) {
            Consumer browser = Consumer.empty("payload-browser");
            Execution.require(
                "payload_browser_copy", Harness.scratch(),
                List.of("sh", "-c", COPY, "sh", site.directory().toString(), browser.directory().toString())
            );
            Path dependencies = site.directory().resolve("node_modules");
            Files.createSymbolicLink(browser.directory().resolve("node_modules"), dependencies);
            browser.copyFrom(Harness.fixture("payload/browser"), ".");
            return browser.edit("src/payload.config.ts", Check::withCustomViewAndMigrations)
                .editJson("package.json", Check::servedToSignedInAccounts);
        }

        private static String withCustomViewAndMigrations(String configuration) {
            String viewed = ConsumerSteps.replaced(
                configuration, "admin: { user:",
                "admin: { components: { views: { proof: { Component: '/views/Proof#Proof', path: '/proof' } } }, user:"
            );
            return ConsumerSteps.replaced(
                viewed, "db: postgresAdapter({ pool:",
                "db: postgresAdapter({ migrationDir: path.resolve(\"target/browser-migrations\"), pool:"
            );
        }

        // The free port the application is served on, and what every signed-in account of the fixture may do. Payload
        // opens the document locks to every account of the admin collection, which the fixture's accounts belong to.
        @SneakyThrows
        private static ObjectNode servedToSignedInAccounts(ObjectNode manifest) {
            ObjectNode settings = manifest.withObjectProperty("airness");
            try (ServerSocket free = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
                settings.put("serverUrl", "http://127.0.0.1:" + free.getLocalPort());
            }
            settings.set("unprivilegedRoutes", JsonText.read(UNPRIVILEGED_ROUTES));
            ObjectNode declared = manifest.withObjectProperty("airnessPayload");
            // A subtree, whose fields the access-boundary specification prints.
            ((ArrayNode) declared.at("/publicAccess/0/fields")).set(0, "title.**");
            ArrayNode access = declared.putArray("signedInAccess");
            Map<String, List<String>> locks = Map.of(
                "create", List.of("*"), "read", List.of("*"), "update", List.of("*"), "delete", List.of()
            );
            locks.forEach(
                (operation, fields) -> fields.forEach(
                    access.addObject().put("entity", "payload-locked-documents").put("operation", operation)
                        .put("reason", "every account edits").putArray("fields")::add
                )
            );
            access.addObject().put("entity", "admin").put("operation", "access")
                .put("reason", "every account of the fixture edits the site");
            return manifest;
        }

        // A real initial schema is generated by Payload, then applied by its migration runner.
        private static void migrated(Consumer browser, Map<String, String> environment) throws IOException {
            String node = Harness.onPath("node").toString();
            Execution loader = Execution.run(
                "payload_browser_loader", browser.directory(), Map.of(),
                List.of(node, "--input-type=module", "--eval", TSX_LOADER)
            );
            PayloadFixtures.succeeded(browser, loader);
            String tsx = loader.lines().stream().reduce((_, last) -> last)
                .orElseThrow(() -> failure("Payload names no TypeScript loader", loader));
            Files.createDirectories(browser.directory().resolve("target/browser-migrations"));
            List<List<String>> steps = List.of(
                List.of("migrate:create", "browser_initial", "--force-accept-warning"), List.of("migrate"),
                List.of("generate:importmap"), List.of("run", "scripts/seed.ts")
            );
            for (List<String> step : steps) {
                List<String> command = Stream.concat(
                    Stream.of(node, "--import", tsx, "node_modules/payload/bin.js"), step.stream()
                ).toList();
                String id = "payload_browser_" + step.getFirst().replace(':', '_');
                PayloadFixtures.require(browser, id, environment, command);
            }
        }

        private static IOException failure(String what, Execution execution) {
            return new IOException(what + System.lineSeparator() + execution);
        }
    }
}

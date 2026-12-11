package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.container.ProjectImageFreshness.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The update report covers the images the repository names: a newer release of the same line, a later major
 * version on its own, a replacing digest and drift for a pinned reference, never a release the blocklist refuses,
 * and an image a registry refuses to show listed as unread, while a registry that fails still fails.
 */
class ProjectImageFreshnessTest {

    private static final String FIRST = "sha256:" + "1".repeat(64);
    private static final String SECOND = "sha256:" + "2".repeat(64);
    private static final String THIRD = "sha256:" + "3".repeat(64);
    private static final String MOCK = "example/oidc-mock";
    private static final String REASON = "RSALv2 from 7.4";
    private static final String TEST_SOURCE = "src/test/java/OidcIT.java:31";

    @Test
    void reportsTheNewestReleaseOfTheLineAndTheNewestMajorApart() {
        try (
            LocalRegistry registry = new LocalRegistry().holding(
                MOCK, tags("7.0.1", "7.0.2", "8.0.0", "8.0.1", "8", "8.0", "8.1.0-rc1", "latest")
            )
        ) {
            ProjectImageFreshness check = check(registry, image("ghcr.io/example/oidc-mock:7.0.1", TEST_SOURCE));

            assertAll(
                () -> assertEquals(1, check.scanned()),
                () -> assertFalse(check.current()),
                () -> assertEquals(
                    List.of(TEST_SOURCE + ": ghcr.io/example/oidc-mock:7.0.1 -> ghcr.io/example/oidc-mock:7.0.2"),
                    check.lines(Section.UPDATES)
                ),
                () -> assertEquals(
                    List.of(TEST_SOURCE + ": ghcr.io/example/oidc-mock:7.0.1 -> ghcr.io/example/oidc-mock:8.0.1"),
                    check.lines(Section.MAJORS)
                ),
                () -> assertEquals(
                    List.of(), check.lines(Section.DRIFTS), "a reference without a digest has none to drift from"
                ),
                () -> assertEquals(List.of(), check.lines(Section.UNREAD))
            );
        }
    }

    @Test
    void keepsTheVariantAndTheBuildNumberOfTheTag() {
        try (
            LocalRegistry registry = new LocalRegistry().holding(
                "library/node", tags("26.8.2-alpine", "26.13.1-alpine", "26.14.0", "26.14-alpine", "27.1.0-alpine")
            ).holding(
                "library/eclipse-temurin", tags("25.0.1_8-jre", "25.0.2_10-jre", "25.0.2_10-jdk", "25.0.3-jre")
            )
        ) {
            ProjectImageFreshness check = check(
                registry,
                image("node:26.8.2-alpine", "Dockerfile:1"),
                image("eclipse-temurin:25.0.1_8-jre", "Dockerfile:9")
            );

            assertEquals(
                List.of(
                    "Dockerfile:1: node:26.8.2-alpine -> node:26.13.1-alpine",
                    "Dockerfile:9: eclipse-temurin:25.0.1_8-jre -> eclipse-temurin:25.0.2_10-jre"
                ),
                check.lines(Section.UPDATES)
            );
            assertEquals(
                List.of("Dockerfile:1: node:26.8.2-alpine -> node:27.1.0-alpine"), check.lines(Section.MAJORS)
            );
        }
    }

    @Test
    void passesOverAReferenceThatNamesNoReleaseWithoutAskingAnyRegistry() {
        try (LocalRegistry registry = new LocalRegistry()) {
            ProjectImageFreshness check = check(
                registry,
                image("node:26-alpine", "Dockerfile:1"),
                image("redis@" + FIRST, "compose.yaml:4 (service cache)"),
                image("redis:latest", "compose.yaml:8 (service queue)"),
                image("redis", "compose.yaml:12 (service store)"),
                image("postgres:${POSTGRES_VERSION}", "compose.yaml:16 (service db)"),
                image("debian:bookworm", "Dockerfile:5")
            );

            assertEquals(0, check.scanned());
            assertTrue(Stream.of(Section.values()).map(check::lines).allMatch(List::isEmpty));
            assertEquals(List.of(), registry.requests());
        }
    }

    @Test
    void namesTheReplacingDigestOfAPinnedReferenceAndItsDrift() {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("18.1", SECOND);
        tags.put("18.2", THIRD);
        try (LocalRegistry registry = new LocalRegistry().holding("library/postgres", tags)) {
            ProjectImageFreshness check = check(
                registry, image("postgres:18.1@" + FIRST, "compose.yaml:3 (service db)")
            );

            assertEquals(
                List.of("compose.yaml:3 (service db): postgres:18.1@" + FIRST + " -> postgres:18.2@" + THIRD),
                check.lines(Section.UPDATES)
            );
            assertEquals(
                List.of(
                    "compose.yaml:3 (service db): postgres:18.1 is pinned to " + FIRST
                        + " but now resolves to " + SECOND
                ),
                check.lines(Section.DRIFTS)
            );
        }
    }

    @Test
    void neverOffersARefusedReleaseAndNamesTheNewestOneItStopsShortOf() {
        List<String> asked = new ArrayList<>();
        Function<String, Optional<String>> blocklist = refusing(Set.of("redis:7.4.2", "redis:8.0.1"), asked);
        try (
            LocalRegistry registry = new LocalRegistry()
                .holding("library/redis", tags("7.2.5", "7.2.6", "7.4.2", "8.0.1"))
        ) {
            ProjectImageFreshness check = new ProjectImageFreshness(
                List.of(image("docker.io/library/redis:7.2.5", "compose.yaml:2 (service cache)")),
                registry.registries(), blocklist
            );

            assertAll(
                () -> assertEquals(
                    List.of(
                        "compose.yaml:2 (service cache): docker.io/library/redis:7.2.5 -> docker.io/library/redis:7.2.6"
                    ),
                    check.lines(Section.UPDATES)
                ),
                () -> assertEquals(List.of(), check.lines(Section.MAJORS), "the only later major is refused"),
                () -> assertEquals(
                    List.of(
                        "compose.yaml:2 (service cache): docker.io/library/redis:7.2.5: the newest release 8.0.1 is"
                            + " refused (" + REASON + "), so the report stops short of it"
                    ),
                    check.lines(Section.REFUSED)
                ),
                () -> assertTrue(asked.contains("redis:7.4.2"), "the blocklist reads the repository in one spelling")
            );
        }
    }

    @Test
    void listsAnImageARegistryRefusesToShowAsUnread() {
        try (LocalRegistry registry = new LocalRegistry()) {
            ProjectImageFreshness check = check(
                registry,
                image("ghcr.io/private/tool:1.0.0", "compose.yaml:7 (service tool)"),
                image("localhost:5000/local/app:1.0.0", "compose.yaml:11 (service app)")
            );

            assertEquals(2, check.scanned());
            assertEquals(List.of(), check.lines(Section.UPDATES));
            List<String> unread = check.lines(Section.UNREAD);
            assertEquals(2, unread.size());
            assertTrue(unread.getFirst().startsWith("compose.yaml:7 (service tool): ghcr.io/private/tool:1.0.0 - "));
            assertTrue(unread.getFirst().contains("refused an anonymous read"), unread.getFirst());
            assertEquals(
                "compose.yaml:11 (service app): localhost:5000/local/app:1.0.0"
                    + " - a registry on this machine is not read",
                unread.getLast()
            );
            assertFalse(registry.requests().stream().anyMatch(request -> request.contains("local/app")));
        }
    }

    @Test
    void failsOnARegistryThatFailsRatherThanListingTheImageAsUnread() {
        try (LocalRegistry registry = new LocalRegistry().failing()) {
            assertThrows(
                IllegalStateException.class, () -> check(registry, image("ghcr.io/example/broken:1.0.0", "a:1"))
            );
        }
    }

    @Test
    void asksOnceAboutAReferenceSeveralFilesNameAndListsEveryPlace() {
        try (LocalRegistry registry = new LocalRegistry().holding(MOCK, tags("7.0.1", "7.0.2"))) {
            ProjectImageFreshness check = check(
                registry,
                image("ghcr.io/example/oidc-mock:7.0.1", TEST_SOURCE),
                image("ghcr.io/example/oidc-mock:7.0.1", "compose.yaml:12 (service oidc)")
            );

            assertEquals(1, check.scanned());
            assertEquals(
                List.of(
                    TEST_SOURCE + ", compose.yaml:12 (service oidc): ghcr.io/example/oidc-mock:7.0.1"
                        + " -> ghcr.io/example/oidc-mock:7.0.2"
                ),
                check.lines(Section.UPDATES)
            );
            assertEquals(List.of("GET /v2/example/oidc-mock/tags/list"), registry.requests());
        }
    }

    @Test
    void reportsOnlyACurrentReleaseAsCurrent() {
        try (
            LocalRegistry registry = new LocalRegistry().holding("rustfs/rustfs", tags("1.0.6", "1.0.7"))
                .holding("library/valkey", tags("8.1.4", "9.0.0"))
        ) {
            ProjectImageFreshness check = check(
                registry, image("rustfs/rustfs:1.0.7@" + FIRST, "scripts/with-services.ts:63")
            );

            assertEquals(1, check.scanned());
            assertTrue(check.current());
            assertTrue(Stream.of(Section.values()).map(check::lines).allMatch(List::isEmpty));
            ProjectImageFreshness behind = check(registry, image("valkey:8.1.4", "compose.yaml:9 (service cache)"));
            assertFalse(behind.current(), "a later major version alone still leaves the tag behind");
        }
    }

    private static ProjectImageFreshness check(LocalRegistry registry, NamedImage... images) {
        return new ProjectImageFreshness(List.of(images), registry.registries(), refusing(Set.of(), new ArrayList<>()));
    }

    // The blocklist as the report reads it: a reason for every refused candidate, nothing for any other.
    private static Function<String, Optional<String>> refusing(Set<String> refused, List<String> asked) {
        return candidate -> {
            asked.add(candidate);
            return refused.contains(candidate) ? Optional.of(REASON) : Optional.empty();
        };
    }

    private static NamedImage image(String reference, String location) {
        return new NamedImage(reference, location);
    }

    private static Map<String, String> tags(String... names) {
        Map<String, String> tags = new LinkedHashMap<>();
        for (String name : names) {
            tags.put(name, FIRST);
        }
        return tags;
    }
}

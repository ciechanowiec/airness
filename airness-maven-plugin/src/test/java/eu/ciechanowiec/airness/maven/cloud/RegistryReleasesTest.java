package eu.ciechanowiec.airness.maven.cloud;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.maven.ArchiveServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Each provider a lock file pins is compared with the newest stable release the registry of OpenTofu lists.
 */
class RegistryReleasesTest {

    private final Path root;
    private final ArchiveServer server;
    private final RegistryReleases releases;

    RegistryReleasesTest(@TempDir Path root, @TempDir Path answers) {
        this.root = root;
        this.server = new ArchiveServer();
        this.releases = new RegistryReleases(this.server.uri("/").toString(), PublisherAnswers.in(answers));
    }

    @AfterEach
    void stop() {
        this.server.close();
    }

    @SneakyThrows
    private Path lock(String module, String text) {
        return Files.writeString(Files.createDirectory(this.root.resolve(module)).resolve(".terraform.lock.hcl"), text);
    }

    private static String pinned(String provider, String version) {
        return """
            # This file is maintained automatically by "tofu init".
            provider "registry.opentofu.org/hashicorp/%s" {
              version     = "%s"
              constraints = "%s"
              hashes = [
                "h1:3vnQJnc9bdykPUQSp9bS2IlGVsFVwL0+d8Kl9Htcmdg=",
              ]
            }
            """.formatted(provider, version, version);
    }

    @Test
    void reportsTheNewestStableReleaseWithEveryLockFileThatIsBehind() {
        this.server.serve(
            "/hashicorp/aws/versions",
            "{\"versions\": [{\"version\": \"7.0.0-beta1\"}, {\"version\": \"6.9.0\"}, {\"version\": \"6.75.0\"}]}"
                .getBytes(UTF_8)
        );
        this.server.serve("/hashicorp/random/versions", "{\"versions\": [{\"version\": \"3.9.1\"}]}".getBytes(UTF_8));
        List<Path> files = List.of(
            this.lock("prod", pinned("aws", "6.74.0") + pinned("random", "3.9.1")),
            this.lock("stage", pinned("aws", "6.74.0")), this.lock("bootstrap", pinned("aws", "6.75.0")),
            this.root.resolve("main.tf")
        );
        assertEquals(
            List.of("prod/.terraform.lock.hcl, stage/.terraform.lock.hcl: hashicorp/aws 6.74.0 -> 6.75.0"),
            this.releases.updates(this.root, files)
        );
    }

    @Test
    void reportsNothingOfAProviderWithoutAStableRelease() {
        this.server.serve(
            "/hashicorp/aws/versions", "{\"versions\": [{\"version\": \"0.2.0-beta1\"}]}".getBytes(UTF_8)
        );
        assertEquals(
            List.of(), this.releases.updates(this.root, List.of(this.lock("prod", pinned("aws", "0.1.0-beta1"))))
        );
    }

    @Test
    void failsWhenTheRegistryCannotBeRead() {
        List<Path> files = List.of(this.lock("prod", pinned("aws", "6.74.0")));
        assertAll(
            () -> assertThrows(IllegalStateException.class, () -> this.releases.updates(this.root, files)),
            () -> {
                this.server.serve("/hashicorp/aws/versions", "{}".getBytes(UTF_8));
                assertThrows(IllegalStateException.class, () -> this.releases.updates(this.root, files));
            }
        );
    }
}

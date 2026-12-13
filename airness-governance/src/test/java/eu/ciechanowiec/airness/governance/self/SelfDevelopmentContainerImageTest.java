package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.report.SuppressionDocument;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The image the development container runs is tagged with the digest of everything it is built from.
 *
 * <p>The tag is the first sixteen hex digits of the SHA-256 of the toolchain manifest, the installer, the Dockerfile
 * and the script that starts the inner Docker daemon, read in that order. A change to any of them is a new tag, so
 * a build never reuses an image built from other files, and the image published as a cache for one set of files is
 * never taken for another.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class SelfDevelopmentContainerImageTest {

    private static final Pattern IMAGE = Pattern.compile("\"image\": \"[^\":]+:([0-9a-f]+)\"");
    private static final Pattern REFERENCE = Pattern.compile("\"image\" ?: ?\"([^\"]+)\"");
    private static final String LIST = "airness-assets/src/main/resources/airness/devcontainer/inventory.json";
    private static final String ASSESSED = "airness-assets/src/main/resources/airness/devcontainer/suppressions.xml";
    private static final int DIGEST_DIGITS = 16;
    private static final List<String> INPUTS = List.of(
        ".airness/toolchain.properties", ".airness/toolchain.sh", ".devcontainer/Dockerfile",
        ".devcontainer/start-docker.sh"
    );

    @Test
    @SneakyThrows
    void tagsTheImageWithTheDigestOfTheToolchainItHolds() {
        Path root = SelfModules.repository();
        Matcher image = IMAGE.matcher(Files.readString(root.resolve(".devcontainer/devcontainer.json")));
        String tag = image.find() ? image.group(1) : "";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String input : INPUTS) {
            digest.update(Files.readAllBytes(root.resolve(input)));
        }
        String expected = HexFormat.of().formatHex(digest.digest()).substring(0, DIGEST_DIGITS);
        assertEquals(
            expected, tag, "set the image tag in .devcontainer/devcontainer.json to the digest of " + INPUTS
        );
    }

    @Test
    @SneakyThrows
    void listsThePackagesOfTheImageTheConfigurationNames() {
        Path root = SelfModules.repository();
        Matcher configured = REFERENCE.matcher(Files.readString(root.resolve(".devcontainer/devcontainer.json")));
        Matcher listed = REFERENCE.matcher(Files.readString(root.resolve(LIST)));
        assertEquals(
            configured.find() ? configured.group(1) : "", listed.find() ? listed.group(1) : "",
            "list the image's packages again with mvn airness:devcontainer-inventory"
        );
    }

    @Test
    void recordsEveryAssessedFindingWithTheNotesEveryEntryCarries() {
        assertEquals(
            List.of(),
            new SuppressionDocument(SelfModules.repository().resolve(ASSESSED)).problems(),
            "the entries Airness records for its dev container answer to the rules a project's entries answer to"
        );
    }
}

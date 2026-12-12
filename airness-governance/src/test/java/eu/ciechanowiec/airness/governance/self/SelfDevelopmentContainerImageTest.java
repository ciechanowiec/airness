package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The image the dev container runs is tagged with the digest of the toolchain it holds.
 *
 * <p>The installer names the directory it installs into by the first sixteen hex digits of the SHA-256 of the
 * toolchain manifest followed by itself, and the image carries that toolchain. Tagging the image with the same
 * digest makes a change to either file a new image, so a build never reuses an image holding another toolchain, and
 * the image published as a cache for one toolchain is never taken for another.
 */
class SelfDevelopmentContainerImageTest {

    private static final Pattern IMAGE = Pattern.compile("\"image\": \"[^\":]+:([0-9a-f]+)\"");
    private static final int DIGEST_DIGITS = 16;

    @Test
    @SneakyThrows
    void tagsTheImageWithTheDigestOfTheToolchainItHolds() {
        Path root = SelfModules.repository();
        Matcher image = IMAGE.matcher(Files.readString(root.resolve(".devcontainer/devcontainer.json")));
        String tag = image.find() ? image.group(1) : "";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(Files.readAllBytes(root.resolve(".airness/toolchain.properties")));
        digest.update(Files.readAllBytes(root.resolve(".airness/toolchain.sh")));
        String expected = HexFormat.of().formatHex(digest.digest()).substring(0, DIGEST_DIGITS);
        assertEquals(
            expected, tag, "set the image tag in .devcontainer/devcontainer.json to the digest of the toolchain files"
        );
    }
}

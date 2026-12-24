package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.SelfModules;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The image Extended verification checks an OpenTofu configuration in holds the release the toolchain installs, so
 * the release that applies the infrastructure is the one that checked it.
 */
class SelfToolchainVersionsTest {

    private static final Pattern IMAGE = Pattern.compile("<opentofu\\.image>[^<@]+:([^<@:]+)@sha256:");

    @Test
    @SneakyThrows
    void checksOpenTofuInTheReleaseTheToolchainInstalls() {
        Path root = SelfModules.repository();
        Properties manifest = new Properties();
        try (Reader reader = Files.newBufferedReader(root.resolve(".airness/toolchain.properties"))) {
            manifest.load(reader);
        }
        Matcher image = IMAGE.matcher(Files.readString(root.resolve("pom.xml")));
        assertEquals(
            manifest.getProperty("opentofu.version"), image.find() ? image.group(1) : "",
            "name the release .airness/toolchain.properties pins in the opentofu.image property of the root pom"
        );
    }
}

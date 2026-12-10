package eu.ciechanowiec.airness.governance.artifact;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * What the build generated for the licenses of the third-party dependencies a finished archive may embed.
 *
 * @param notices        the third-party notices the build generated, empty when it generated none
 * @param lgplOnly       the archive of each resolved dependency that every admitted license binds to the GNU Lesser
 *                       General Public License, with its coordinate
 * @param thirdParty     the archives of the resolved dependencies outside the project's own group, whose bytes in the
 *                       finished archive need notices, since a sibling module's are the project's own
 * @param relocations    the package prefixes the module's packaging renames, slash-separated, as the shade
 *                       plugin's relocation patterns name them
 * @param productLicense the product's own license the build generated beside the notices, empty when it generated
 *                       none
 */
public record ArtifactNotices(
    String notices, Map<Path, String> lgplOnly, List<Path> thirdParty, List<String> relocations, String productLicense
) {

    /**
     * A build that resolved no third-party dependency, so no license rule has anything to read.
     */
    public static final ArtifactNotices NONE = new ArtifactNotices("", Map.of(), List.of(), List.of(), "");

    /**
     * Copies the collections, so the generated data cannot change after it was read.
     *
     * @param notices        the generated notices, or empty
     * @param lgplOnly       the LGPL-only dependency archives with their coordinates
     * @param thirdParty     the third-party dependency archives
     * @param relocations    the relocated package prefixes
     * @param productLicense the generated product license, or empty
     */
    public ArtifactNotices {
        lgplOnly = Map.copyOf(lgplOnly);
        thirdParty = List.copyOf(thirdParty);
        relocations = List.copyOf(relocations);
    }

    /**
     * The same data without any relocation, as a module that binds no relocating plugin has.
     *
     * @param notices    the generated notices, or empty
     * @param lgplOnly   the LGPL-only dependency archives with their coordinates
     * @param thirdParty the third-party dependency archives
     */
    public ArtifactNotices(String notices, Map<Path, String> lgplOnly, List<Path> thirdParty) {
        this(notices, lgplOnly, thirdParty, List.of(), "");
    }

    /**
     * The same data without a generated product license, as a build that named no product license has.
     *
     * @param notices     the generated notices, or empty
     * @param lgplOnly    the LGPL-only dependency archives with their coordinates
     * @param thirdParty  the third-party dependency archives
     * @param relocations the relocated package prefixes
     */
    public ArtifactNotices(
        String notices, Map<Path, String> lgplOnly, List<Path> thirdParty, List<String> relocations
    ) {
        this(notices, lgplOnly, thirdParty, relocations, "");
    }
}

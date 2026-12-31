package eu.ciechanowiec.airness.governance.software;

/**
 * A container image the build creates.
 *
 * @param path the path of its Dockerfile, relative to the repository
 * @param base the image its final stage is built on
 */
public record SoftwareImage(String path, String base) {
}

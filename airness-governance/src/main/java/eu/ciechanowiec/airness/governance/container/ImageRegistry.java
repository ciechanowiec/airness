package eu.ciechanowiec.airness.governance.container;

import java.util.List;

/**
 * What the update report asks the registry an image comes from.
 */
interface ImageRegistry {

    /**
     * Every tag of the image.
     *
     * @param image the image
     * @return the tag names
     */
    List<String> tags(DockerReference image);

    /**
     * The digest a tag of the image names now.
     *
     * @param image the image
     * @param tag   the tag
     * @return the digest, such as {@code sha256:...}
     */
    String digest(DockerReference image, String tag);
}

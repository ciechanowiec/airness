package eu.ciechanowiec.airness.governance.notices;

import java.util.List;
import java.util.Map;

/**
 * One third-party component a product ships, as its notices name it.
 *
 * @param name     the component's identity: a Maven coordinate, an npm package URL or a repository path
 * @param licenses the licenses its supplier declares, each one alternative
 * @param source   where the component's source is obtained, empty when the license asks for no such pointer
 * @param notices  the license, notice and copying files the component carries itself, by file name, and the
 *                 copyright lines read from its source under {@link #SOURCE_COPYRIGHTS}
 */
public record NoticeComponent(String name, List<String> licenses, String source, Map<String, String> notices) {

    /**
     * The name the copyright lines read from a component's source carry among its notices, which the notices present
     * apart from the files the component carries.
     */
    public static final String SOURCE_COPYRIGHTS = "Copyright notices in the component's source";

    /**
     * Copies every collection, so a component cannot change after it was read.
     *
     * @param name     the component's identity
     * @param licenses the declared alternatives
     * @param source   the source pointer, or empty
     * @param notices  the component's own license files
     */
    public NoticeComponent {
        licenses = List.copyOf(licenses);
        notices = Map.copyOf(notices);
    }
}

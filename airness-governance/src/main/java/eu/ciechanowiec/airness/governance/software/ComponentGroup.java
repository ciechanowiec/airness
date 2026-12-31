package eu.ciechanowiec.airness.governance.software;

import java.util.Locale;

/**
 * What a project uses a component for, in the order the report lists the groups.
 */
public enum ComponentGroup {

    /**
     * The component is installed as part of the project.
     */
    INCLUDED,

    /**
     * The component is in a container image in addition to the project.
     */
    IMAGE,

    /**
     * The component only develops, tests or builds the project.
     */
    DEVELOPMENT,

    /**
     * The component is limited to other platforms, so the build didn't install it.
     */
    ABSENT;

    /**
     * The name the template knows the group by.
     *
     * @return such as {@code included}
     */
    public String key() {
        return this.name().toLowerCase(Locale.ROOT);
    }
}

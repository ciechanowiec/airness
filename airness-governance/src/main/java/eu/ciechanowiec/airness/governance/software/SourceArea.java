package eu.ciechanowiec.airness.governance.software;

/**
 * The types of files the source code consists of, in the order the report shows them.
 */
public enum SourceArea {

    /**
     * Code of the application itself.
     */
    APPLICATION("Application code"),

    /**
     * Tests and what they need.
     */
    TESTS("Tests"),

    /**
     * Code that only builds or operates the project.
     */
    SCRIPTS("Scripts"),

    /**
     * Texts for people.
     */
    DOCUMENTATION("Documentation"),

    /**
     * Settings.
     */
    CONFIGURATION("Configuration"),

    /**
     * Files a tool writes.
     */
    GENERATED("Generated files");

    private final String label;

    SourceArea(String label) {
        this.label = label;
    }

    /**
     * The type as the report names it.
     *
     * @return the label
     */
    public String label() {
        return this.label;
    }
}

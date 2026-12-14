package eu.ciechanowiec.airness.governance.notices;

/**
 * What kind of thing a third-party component is, in the order the notices group the kinds.
 */
enum ComponentKind {

    /**
     * A Java library, named by its Maven coordinate.
     */
    MAVEN("Java libraries (Maven)", "Java library (Maven)"),

    /**
     * A Ruby gem a dependency embeds, named by its declaration under the module's embedded directory.
     */
    GEM("Ruby gems", "Ruby gem"),

    /**
     * A JavaScript package, named by its npm package URL.
     */
    NPM("JavaScript packages (npm)", "JavaScript package (npm)"),

    /**
     * Any other file the product bundles, such as a font or a model, named by its path, address or declaration.
     */
    OTHER("Other bundled files", "Other bundled file");

    private final String group;
    private final String single;

    ComponentKind(String group, String single) {
        this.group = group;
        this.single = single;
    }

    /**
     * The heading of the kind's group in the index.
     *
     * @return the plural name
     */
    String group() {
        return this.group;
    }

    /**
     * How one component of the kind is described in its section.
     *
     * @return the singular name
     */
    String single() {
        return this.single;
    }
}

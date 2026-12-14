package eu.ciechanowiec.airness.governance.notices;

import java.util.List;
import java.util.stream.Stream;

/**
 * A component as the notices present it: with the number the index, its section and the LGPL part all name it by,
 * how it is identified, and the license the product takes it under.
 *
 * @param number       the component's number, counted from one in the order of the index
 * @param component    the component
 * @param license      the license the product takes it under, or what its supplier declares when the allowlist
 *                     refuses it
 * @param admitted     whether the allowlist admits it
 * @param alternatives the other licenses an admitted component is offered under, as its supplier declares them
 */
record NumberedComponent(
    int number, NoticeComponent component, String license, boolean admitted, List<String> alternatives
) {

    private static final String CONJUNCTION = " AND ";

    /**
     * Copies the alternatives, so the component cannot change after it was numbered.
     *
     * @param number       the component's number
     * @param component    the component
     * @param license      its license
     * @param admitted     whether the allowlist admits it
     * @param alternatives its other licenses
     */
    NumberedComponent {
        alternatives = List.copyOf(alternatives);
    }

    /**
     * How the component is identified: its kind, short name and version.
     *
     * @return the identity
     */
    ComponentIdentity identity() {
        return ComponentIdentity.of(this.component.name());
    }

    /**
     * The component's number as the notices write it, which a reader searches for.
     *
     * @return the number in brackets
     */
    String mark() {
        return "[" + this.number + ']';
    }

    /**
     * Each license the product takes the component under, every one of which the notices quote in full.
     *
     * @return the licenses, none for a component the allowlist refuses
     */
    List<String> licenses() {
        return this.admitted ? Stream.of(this.license.split(CONJUNCTION, -1)).map(String::strip).toList() : List.of();
    }
}

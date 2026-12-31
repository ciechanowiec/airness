package eu.ciechanowiec.airness.governance.software;

import java.util.List;

/**
 * A license text the report prints once for every component that provides it.
 *
 * @param body   the text, without the copyright notices that differ between the components
 * @param shared whether notices that all the components share stay in the text
 * @param owners the components, grouped by the notices of their own
 */
public record SharedLicense(String body, boolean shared, List<Owner> owners) {

    public SharedLicense {
        owners = List.copyOf(owners);
    }

    /**
     * Components whose copy of the text carries the same notices.
     *
     * @param notice     the lines of the notices, empty when the text holds them all
     * @param references the references of the components
     */
    public record Owner(List<String> notice, List<String> references) {

        public Owner {
            notice = List.copyOf(notice);
            references = List.copyOf(references);
        }
    }
}

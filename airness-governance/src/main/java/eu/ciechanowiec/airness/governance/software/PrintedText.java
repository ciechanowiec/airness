package eu.ciechanowiec.airness.governance.software;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * A license text as the template prints it, with one row for each component that provides it.
 */
@UtilityClass
public final class PrintedText {

    static Map<String, Object> of(int number, SharedLicense text, Map<String, ReportedComponent> components) {
        List<Holder> holders = text.owners().stream().flatMap(
            owner -> owner.references().stream().filter(components::containsKey).map(components::get)
                .map(component -> new Holder(component.name(), component.version(), owner.notice()))
        ).sorted(Comparator.comparing(Holder::name).thenComparing(Holder::version)).toList();
        return Map.of(
            "number", number, "body", text.body(), "shared", text.shared(), "owners", text.owners().size(), "holders",
            holders
        );
    }

    /**
     * A component that provides the text.
     *
     * @param name    its name
     * @param version its version
     * @param notice  the lines of its own copyright notices
     */
    public record Holder(String name, String version, List<String> notice) {

        public Holder {
            notice = List.copyOf(notice);
        }
    }
}

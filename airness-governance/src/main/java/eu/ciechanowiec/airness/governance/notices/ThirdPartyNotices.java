package eu.ciechanowiec.airness.governance.notices;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The one third-party notices file a product that ships third-party code carries.
 *
 * <p>It is written from the data the license check judges, so the product and the compliance report cannot
 * disagree about what it holds. Each component is named with the license the product takes it under, which for a
 * component offered under a choice is the permissive one, followed by the license and notice files the component
 * carries itself, each under its own name, so no text reads as the product's own and none overwrites another. A
 * component whose license asks for its source is named with where the source is obtained. The components shipped
 * under the GNU Lesser General Public License are listed again with the permission that license asks the product's
 * terms to grant. The canonical text of every license named closes the file, once each, which answers for the many
 * components that carry no license file of their own.
 *
 * <p>The text is deterministic: the same components in any order give the same bytes, which is what lets the
 * finished-archive check compare the copy a product carries with the one generated.
 */
public final class ThirdPartyNotices {

    /**
     * The file name the notices carry in every product.
     */
    public static final String FILE = "THIRD-PARTY-NOTICES.txt";

    private static final String RULE = "=".repeat(78);
    private static final String CONJUNCTION = " AND ";
    private static final int TEXT_CAPACITY = 4096;
    private static final int BLOCK_CAPACITY = 512;
    private static final String TITLE = "THIRD-PARTY NOTICES\n\n";
    private static final String OPENING = """
        This product includes the third-party components listed below. Each is named with the license this
        product ships it under, followed by the license and notice files the component carries itself.
        The full text of every license named here follows the components.
        """;
    private static final String LGPL_SECTION = "\n" + RULE + """

        Components under the GNU Lesser General Public License

        You may modify the components listed below, replace them with modified versions, and reverse
        engineer this product to debug such modifications, whatever other terms this product is
        distributed under. Each ships as its own unmodified file, and the source of each is
        obtained where its entry above says.

        """;
    private static final String BLOCK_RULE = "\n" + RULE + "\n";
    private static final String TEXTS_HEADING = "\n" + RULE + "\nLicense texts\n";

    private final ReportLicensePolicy policy;
    private final List<NoticeComponent> components;
    private final String product;

    /**
     * Names the components the notices cover, the first of any that share a name standing for them all.
     *
     * @param policy     the allowlist the license check judges by
     * @param components the shipped third-party components
     */
    public ThirdPartyNotices(ReportLicensePolicy policy, Collection<NoticeComponent> components) {
        this(policy, components, "");
    }

    /**
     * Names the components the notices cover and the product that ships them, whose own license the notices point
     * to.
     *
     * @param policy     the allowlist the license check judges by
     * @param components the shipped third-party components
     * @param product    the product's name, version and licenses, as {@link ProductLicense#described()} gives them,
     *                   or empty for notices that name no product
     */
    public ThirdPartyNotices(ReportLicensePolicy policy, Collection<NoticeComponent> components, String product) {
        this.product = product;
        this.policy = policy;
        this.components = List.copyOf(
            components.stream().collect(
                Collectors.toMap(NoticeComponent::name, Function.identity(), (first, _) -> first, TreeMap::new)
            ).values()
        );
    }

    /**
     * The license a product takes a component under. A component the allowlist refuses, which only a report-only
     * build ships, is named with what its supplier declares, and the license check fails it.
     *
     * @param component a shipped component
     * @return the chosen alternative, or the declarations of a refused component
     */
    public String license(NoticeComponent component) {
        if (!this.admitted(component)) {
            return "Not admitted: " + (component.licenses().isEmpty() ? "none declared"
                : String.join(" OR ", component.licenses()));
        }
        return this.policy.chosen(component.licenses());
    }

    private boolean admitted(NoticeComponent component) {
        return this.policy.classification(component.licenses()) != LicenseClass.OUTSIDE_POLICY;
    }

    /**
     * Whether a component binds the product to the GNU Lesser General Public License whatever it chooses.
     *
     * @param component a shipped component
     * @return whether every admitted alternative names an LGPL license
     */
    public boolean lgplOnly(NoticeComponent component) {
        return this.policy.lgplOnly(component.licenses());
    }

    /**
     * The components the notices cover, ordered by name.
     *
     * @return the components
     */
    public List<NoticeComponent> components() {
        return this.components;
    }

    /**
     * The notices file.
     *
     * @return its text
     */
    public String text() {
        StringBuilder text = new StringBuilder(TEXT_CAPACITY).append(TITLE);
        if (!this.product.isBlank()) {
            text.append(this.product).append(", as ").append(ProductLicense.FILE).append(
                " beside this file states.\n\n"
            );
        }
        text.append(OPENING);
        this.components.forEach(component -> text.append(this.block(component)));
        List<NoticeComponent> lesser = this.components.stream().filter(this::lgplOnly).toList();
        if (!lesser.isEmpty()) {
            text.append(LGPL_SECTION);
            lesser.forEach(component -> text.append("- ").append(component.name()).append('\n'));
        }
        text.append(TEXTS_HEADING);
        this.licenses().forEach(
            (license, body) -> text.append("\n--- ").append(license).append(" ---\n\n")
                .append(body.orElse("This license has no text.")).append('\n')
        );
        return text.toString();
    }

    private String block(NoticeComponent component) {
        StringBuilder block = new StringBuilder(BLOCK_CAPACITY).append(BLOCK_RULE)
            .append(component.name()).append("\nLicense: ").append(this.license(component)).append('\n');
        if (component.licenses().size() > 1) {
            block.append("Offered under a choice of: ").append(String.join(" | ", component.licenses())).append('\n');
        }
        if (!component.source().isEmpty()) {
            block.append("Source: ").append(component.source()).append('\n');
        }
        component.notices().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(
            notice -> block.append("\n--- ").append(notice.getKey()).append(" ---\n\n")
                .append(normalized(notice.getValue())).append('\n')
        );
        return block.toString();
    }

    private SequencedMap<String, Optional<String>> licenses() {
        return this.components.stream()
            .filter(this::admitted)
            .flatMap(component -> Stream.of(this.license(component).split(CONJUNCTION, -1)))
            .map(String::strip)
            .distinct()
            .collect(Collectors.toMap(Function.identity(), LicenseTexts::of, (first, _) -> first, TreeMap::new));
    }

    private static String normalized(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n').lines().map(String::stripTrailing)
            .collect(Collectors.joining("\n")).strip();
    }
}

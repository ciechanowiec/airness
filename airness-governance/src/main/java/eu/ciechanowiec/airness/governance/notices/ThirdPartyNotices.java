package eu.ciechanowiec.airness.governance.notices;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;

/**
 * The one third-party notices file a product that ships third-party code carries.
 *
 * <p>It names no component of the base image a product ships in as a container image, and says so in its opening:
 * those stay under the licenses that image carries.
 *
 * <p>It is written from the data the license check judges, so the product and the software report cannot disagree about
 * what it holds. It is written for a reader who opens it without knowing what it is: it opens by saying so and by
 * showing how to find one's way, then follows in parts. A summary counts the components under each license. An index
 * lists every component by kind, numbered, with its version and the license the product takes it under, which for a
 * component offered under a choice is the permissive one. A section per component, under the same number, names its
 * kind and full identity, that license and the others it is offered under, where its source is obtained when its
 * license asks for that, the copyright lines read from its source, and the license and notice files it carries itself,
 * each verbatim under its own name, so no text reads as the product's own and none overwrites another. A text that
 * several files share stands once, and the later files name the first. The components shipped under the GNU Lesser
 * General Public License are listed again with the permission that license asks the product's terms to grant. The
 * canonical text of every license named closes the file, once each, which answers for the many components that carry no
 * license file of their own.
 *
 * <p>The text is deterministic: the same components in any order give the same bytes, which is what lets the
 * finished-archive check compare the copy a product carries with the one generated.
 */
public final class ThirdPartyNotices {

    /**
     * The file name the notices carry in every product.
     */
    public static final String FILE = "THIRD-PARTY-NOTICES.txt";

    private static final String INDENT = "  ";
    private static final String PART = "PART ";
    private static final int COMPONENTS_PART = 3;
    private static final int EXAMPLE = 42;

    private final ReportLicensePolicy policy;
    private final List<NoticeComponent> components;
    private final @Nullable ProductLicense product;

    /**
     * Names the components the notices cover, the first of any that share a name standing for them all.
     *
     * @param policy     the allowlist the license check judges by
     * @param components the shipped third-party components
     */
    public ThirdPartyNotices(ReportLicensePolicy policy, Collection<NoticeComponent> components) {
        this(policy, components, null);
    }

    /**
     * Names the components the notices cover and the product that ships them, whose name and version the notices
     * open with and whose own license they point to.
     *
     * @param policy     the allowlist the license check judges by
     * @param components the shipped third-party components
     * @param product    the product's own license, or {@code null} for notices that name no product
     */
    public ThirdPartyNotices(
        ReportLicensePolicy policy, Collection<NoticeComponent> components, @Nullable ProductLicense product
    ) {
        this.product = product;
        this.policy = policy;
        Map<String, NoticeComponent> named = components.stream().collect(
            Collectors.toMap(NoticeComponent::name, Function.identity(), (first, _) -> first, TreeMap::new)
        );
        this.components = List.copyOf(
            named.values().stream().sorted(
                Comparator.comparing(component -> ComponentIdentity.of(component.name()), ComponentIdentity.ORDER)
            ).toList()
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
     * The components the notices cover, in the order they number them: by kind, then by name.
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
        List<NumberedComponent> numbered = IntStream.range(0, this.components.size())
            .mapToObj(index -> this.numbered(index + 1, this.components.get(index))).toList();
        List<NumberedComponent> lesser = numbered.stream().filter(component -> this.lgplOnly(component.component()))
            .toList();
        SequencedMap<String, Optional<String>> texts = texts(numbered);
        ProductName name = new ProductName(this.named().map(ProductLicense::name).orElse(""));
        PlainText out = new PlainText();
        this.opening(out, name);
        guide(out, !lesser.isEmpty(), numbered, texts.keySet());
        out.part(PART + "1  SUMMARY");
        new SummaryPart(numbered, name).write(out);
        out.part(PART + "2  INDEX");
        new IndexPart(numbered).write(out);
        out.part(PART + COMPONENTS_PART + "  COMPONENTS");
        int textsPart = COMPONENTS_PART + (lesser.isEmpty() ? 1 : 2);
        ComponentSection sections = new ComponentSection(
            texts.entrySet().stream().filter(text -> text.getValue().isPresent()).map(Map.Entry::getKey).toList(),
            textsPart
        );
        numbered.forEach(component -> sections.write(out, component));
        if (!lesser.isEmpty()) {
            lesser(out, lesser);
        }
        if (!texts.isEmpty()) {
            out.part(PART + textsPart + "  LICENSE TEXTS");
            new LicenseTextsPart(texts, numbered).write(out);
        }
        return out.text();
    }

    private Optional<ProductLicense> named() {
        return Optional.ofNullable(this.product);
    }

    private NumberedComponent numbered(int number, NoticeComponent component) {
        String license = this.license(component);
        boolean admitted = this.admitted(component);
        List<String> alternatives = admitted ? component.licenses().stream()
            .filter(alternative -> !this.policy.display(alternative).equals(license)).distinct().toList() : List.of();
        return new NumberedComponent(number, component, license, admitted, alternatives);
    }

    private void opening(PlainText out, ProductName name) {
        List<String> title = new ArrayList<>(List.of("THIRD-PARTY NOTICES"));
        this.named().map(ProductLicense::product).filter(heading -> !heading.isBlank()).ifPresent(title::add);
        out.title(title).blank().line("WHAT THIS FILE IS").blank().wrapped(
            INDENT, name.subject() + " is built partly from software that other people and organizations wrote: its"
                + " third-party components. Their licenses allow this on conditions, most often that their copyright"
                + " notices and license texts travel with the product. This file carries them."
        ).blank().wrapped(
            INDENT, this.named().map(
                license -> license.described() + ", as " + ProductLicense.FILE + ", next to"
                    + " this file, states. "
            ).orElse("") + "Each component below stays under its own license, which"
                + " this file names. When " + name.object() + " ships as a container image, the components of its"
                + " base image are not listed in this file; they stay under the licenses that the base image carries."
        ).blank().wrapped(INDENT, "If you pass " + name.object() + " on to others, pass this file on with it.")
            .blank();
    }

    private static void guide(
        PlainText out, boolean lesser, List<NumberedComponent> numbered, Collection<String> texts
    ) {
        boolean quoted = !texts.isEmpty();
        out.line("HOW TO FIND YOUR WAY").blank()
            .wrapped("  Part 1  Summary        ", "how many components, under which licenses")
            .wrapped("  Part 2  Index          ", "every component with its number, version and license")
            .wrapped(
                "  Part 3  Components     ", "one section per component: its license, its copyright notices and"
                    + " the license files it carries itself"
            );
        int part = COMPONENTS_PART;
        if (lesser) {
            part++;
            out.wrapped(
                "  Part " + part + "  LGPL rights    ", "what you may do with the components under the GNU Lesser"
                    + " General Public License"
            );
        }
        if (quoted) {
            part++;
            out.wrapped("  Part " + part + "  License texts  ", "the full text of every license named in this file");
        }
        out.blank().wrapped(
            INDENT, "To jump to a component, search for its number in brackets, such as "
                + PlainText.kept("\"[" + Math.min(EXAMPLE, numbered.size()) + "]\"") + '.'
        );
        if (quoted) {
            out.wrapped(
                INDENT, "To jump to a license text, search for " + PlainText.kept("\"LICENSE TEXT: \"")
                    + " and its identifier, such as "
                    + PlainText.kept('"' + LicenseTextsPart.anchor(common(numbered, texts)) + '"') + '.'
            );
        }
        out.blank();
    }

    private static void lesser(PlainText out, List<NumberedComponent> lesser) {
        out.part(PART + (COMPONENTS_PART + 1) + "  LGPL RIGHTS").wrapped(
            INDENT, "You may modify the components listed below, replace them with modified versions, and reverse"
                + " engineer this product to debug such modifications, whatever other terms this product is"
                + " distributed under. Each ships as its own unmodified file, and the source of each is obtained"
                + " where its section in " + PlainText.kept("part " + COMPONENTS_PART) + " says."
        ).blank();
        int width = lesser.getLast().mark().length();
        lesser.forEach(
            component -> out.line(
                " ".repeat(INDENT.length() * 2 + width - component.mark().length()) + component.mark() + "  "
                    + component.identity().title()
            )
        );
        out.blank();
    }

    // The licenses the notices quote, in alphabetical order, each with its text or none.
    private static SequencedMap<String, Optional<String>> texts(List<NumberedComponent> numbered) {
        return numbered.stream().flatMap(component -> component.licenses().stream()).distinct()
            .sorted(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder())).collect(
                Collectors.toMap(Function.identity(), LicenseTexts::of, (first, _) -> first, LinkedHashMap::new)
            );
    }

    // The license most components use, which the guide gives as the example of a search.
    private static String common(List<NumberedComponent> numbered, Collection<String> quoted) {
        Map<String, Long> uses = numbered.stream().flatMap(component -> component.licenses().stream())
            .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        return quoted.stream().max(
            Comparator.<String, Long>comparing(uses::get).thenComparing(String.CASE_INSENSITIVE_ORDER.reversed())
        ).orElseThrow();
    }
}

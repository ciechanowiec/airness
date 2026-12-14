package eu.ciechanowiec.airness.governance.notices;

import eu.ciechanowiec.airness.governance.metadata.ProjectLicenses;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The license of the product itself, as the product carries it beside its third-party notices.
 *
 * <p>A repackaged product that carries the notices of everything it embeds and nothing of its own reads as a product
 * under no license, or, once a dependency's license file reaches its root, under that dependency's. The project's
 * model already states the license by its SPDX identifiers, the year the project began and who holds it, so the file
 * is written from those: a title naming the product and its version, a statement of its licenses and its copyright,
 * then the canonical text of each license, whose copyright template is filled with the year and the holder. A
 * proprietary product reserves every right instead of quoting a text.
 *
 * @param name     the product's name, empty when it has none
 * @param version  the product's version, empty when it has none
 * @param licenses the SPDX identifiers the project states, or {@code LicenseRef-Proprietary}
 * @param holder   who holds the copyright, empty when the model names nobody
 * @param year     the year the project began, empty when the model states none
 * @param texts    the canonical text of each license that has one, by identifier
 */
public record ProductLicense(
    String name, String version, List<String> licenses, String holder, String year, Map<String, String> texts
) {

    /**
     * The file name the product license carries in every product, beside {@link ThirdPartyNotices#FILE}.
     *
     * <p>It names the product rather than a dependency, and so stays clear of the names the repackaging filter leaves
     * out of every archive.
     */
    public static final String FILE = "PRODUCT-LICENSE.txt";

    /**
     * Copies the collections, so the license cannot change after it was read.
     *
     * @param name     the product's name, or empty
     * @param version  the product's version, or empty
     * @param licenses the stated licenses
     * @param holder   the copyright holder, or empty
     * @param year     the inception year, or empty
     * @param texts    the canonical texts by identifier
     */
    public ProductLicense {
        licenses = List.copyOf(licenses);
        texts = Map.copyOf(texts);
    }

    /**
     * The product's name and version, as the titles of its license and its notices show them.
     *
     * @return the name followed by the version, empty when the product has neither
     */
    public String product() {
        return (this.name() + ' ' + this.version()).strip();
    }

    /**
     * The sentence that names the product and the licenses it is under, without its closing period.
     *
     * @return the clause naming the product and its licenses
     */
    public String described() {
        return "%s is licensed under %s".formatted(
            new ProductName(this.name()).subject(), String.join(" and ", this.licenses())
        );
    }

    /**
     * The file.
     *
     * @return its text
     */
    public String text() {
        ProductName product = new ProductName(this.name());
        PlainText text = new PlainText().title(
            this.product().isEmpty() ? List.of("PRODUCT LICENSE") : List.of("PRODUCT LICENSE", this.product())
        ).blank().line(this.described() + '.');
        this.copyright().ifPresent(text::line);
        boolean quoted = this.licenses().stream().anyMatch(license -> !ProjectLicenses.PROPRIETARY.equals(license));
        String follows = this.licenses().size() > 1 ? "The full license texts follow. "
            : "The full license text follows. ";
        text.blank().wrapped(
            "", (quoted ? follows : "") + "The third-party components " + product.object() + " includes stay under"
                + " their own licenses; " + ThirdPartyNotices.FILE + ", next to this file, lists them."
        );
        for (String license : this.licenses()) {
            text.blank().line(PlainText.LIGHT_RULE).line(license).line(PlainText.LIGHT_RULE).blank()
                .line(this.body(license));
        }
        return text.text();
    }

    private Optional<String> copyright() {
        String years = this.year().isBlank() ? "" : this.year() + ' ';
        return this.holder().isBlank() ? Optional.empty() : Optional.of("Copyright " + years + this.holder() + '.');
    }

    private String body(String license) {
        if (ProjectLicenses.PROPRIETARY.equals(license)) {
            return "All rights reserved.";
        }
        return Optional.ofNullable(this.texts().get(license))
            .map(text -> new CopyrightTemplate(this.year(), this.holder()).filled(text))
            .map(CanonicalText::laidOut)
            .orElse("The text of this license is published at https://spdx.org/licenses/" + license + ".html");
    }
}

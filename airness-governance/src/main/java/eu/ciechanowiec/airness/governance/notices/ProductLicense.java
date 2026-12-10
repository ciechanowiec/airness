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
 * is written from those: a heading naming the product, its licenses and its copyright, then the canonical text of
 * each license. A proprietary product reserves every right instead of quoting a text.
 *
 * @param product  the product's name and version, as a reader is told them
 * @param licenses the SPDX identifiers the project states, or {@code LicenseRef-Proprietary}
 * @param holder   who holds the copyright, empty when the model names nobody
 * @param year     the year the project began, empty when the model states none
 * @param texts    the canonical text of each license that has one, by identifier
 */
public record ProductLicense(
    String product, List<String> licenses, String holder, String year, Map<String, String> texts
) {

    /**
     * The file name the product license carries in every product, beside {@link ThirdPartyNotices#FILE}.
     *
     * <p>It names the product rather than a dependency, and so stays clear of the names the repackaging filter leaves
     * out of every archive.
     */
    public static final String FILE = "PRODUCT-LICENSE.txt";

    private static final String RULE = "=".repeat(78);
    private static final int TEXT_CAPACITY = 2048;

    /**
     * Copies the collections, so the license cannot change after it was read.
     *
     * @param product  the product's name and version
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
     * How the product is named in its notices: its name and version and the licenses it is under, as a clause.
     *
     * @return the clause naming the product, its version and its licenses
     */
    public String described() {
        return "%s is licensed under %s".formatted(this.product(), String.join(" and ", this.licenses()));
    }

    /**
     * The file.
     *
     * @return its text
     */
    public String text() {
        StringBuilder text = new StringBuilder(TEXT_CAPACITY).append(this.product()).append("\n\nLicensed under ")
            .append(String.join(" and ", this.licenses())).append(".\n");
        this.copyright().ifPresent(line -> text.append(line).append('\n'));
        for (String license : this.licenses()) {
            text.append('\n').append(RULE).append("\n--- ").append(license).append(" ---\n\n")
                .append(this.body(license)).append('\n');
        }
        return text.toString();
    }

    private Optional<String> copyright() {
        String years = this.year().isBlank() ? "" : this.year() + ' ';
        return this.holder().isBlank() ? Optional.empty() : Optional.of("Copyright " + years + this.holder() + '.');
    }

    private String body(String license) {
        if (ProjectLicenses.PROPRIETARY.equals(license)) {
            return "All rights reserved.";
        }
        return Optional.ofNullable(this.texts().get(license)).map(String::strip)
            .orElse("The text of this license is published at https://spdx.org/licenses/" + license + ".html");
    }
}

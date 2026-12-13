package eu.ciechanowiec.airness.governance.report;

import java.util.List;
import java.util.Optional;

/**
 * One entry of a suppression document, as far as an entry that excuses a package by its package URL is read.
 *
 * @param packageUrl the package URL the entry names literally, empty when it names none or names a pattern
 * @param advisories the advisories the entry names
 * @param notes      the entry's notes, as written
 */
public record SuppressionEntry(Optional<String> packageUrl, List<String> advisories, String notes) {

    public SuppressionEntry {
        advisories = List.copyOf(advisories);
    }

    /**
     * Whether the entry excuses an advisory, named by any of its identifiers, in the package a package URL names.
     * Package URLs are compared without their qualifiers, which say where a package was built rather than which
     * package it is.
     *
     * @param purl        the package URL of the package the advisory reaches
     * @param identifiers the advisory's identifier and aliases
     * @return whether the entry names both
     */
    public boolean excuses(String purl, List<String> identifiers) {
        return this.packageUrl.map(SuppressionEntry::unqualified).filter(unqualified(purl)::equals).isPresent()
            && identifiers.stream().anyMatch(this.advisories::contains);
    }

    /**
     * The package URL without its qualifiers and subpath.
     *
     * @param purl a package URL
     * @return such as {@code pkg:deb/ubuntu/curl@8.18.0-1ubuntu2.8}
     */
    public static String unqualified(String purl) {
        int end = purl.length();
        for (char separator : "?#".toCharArray()) {
            int index = purl.indexOf(separator);
            end = index < 0 ? end : Math.min(end, index);
        }
        return purl.substring(0, end);
    }
}

package eu.ciechanowiec.airness.governance.report;

import java.util.Collection;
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

    private static final String CVE = "CVE-";

    public SuppressionEntry {
        advisories = List.copyOf(advisories);
    }

    /**
     * Whether the entry excuses an advisory in the package a package URL names: it names the advisory itself, or an
     * identifier the advisory shares with it. An advisory that answers several CVEs, as a distribution's notice does,
     * is
     * excused only by its own name or by all of them, since the reason for one says nothing about the others.
     * Package URLs are compared without their qualifiers, which say where a package was built rather than which
     * package it is.
     *
     * @param purl        the package URL of the package the advisory reaches
     * @param identity    the advisory's own identifier
     * @param identifiers the advisory's identifier and aliases, those of the vulnerabilities it answers included
     * @return whether the entry names both
     */
    public boolean excuses(String purl, String identity, Collection<String> identifiers) {
        return this.packageUrl.map(SuppressionEntry::unqualified).filter(unqualified(purl)::equals).isPresent()
            && this.names(identity, identifiers);
    }

    private boolean names(String identity, Collection<String> identifiers) {
        List<String> answered = identifiers.stream().filter(name -> name.startsWith(CVE)).distinct().toList();
        boolean several = answered.size() > 1;
        return this.advisories.contains(identity) || (several ? this.advisories.containsAll(answered)
            : identifiers.stream().anyMatch(this.advisories::contains));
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

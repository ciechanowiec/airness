package eu.ciechanowiec.airness.governance.report;

import java.util.List;

/**
 * A package a container image the build ships holds.
 *
 * <p>The license policy judges the Maven and npm packages alone. A system package of an image, which the
 * distribution's package manager installed, carries the licenses its distribution declares, and is
 * listed so a reader sees everything the image ships.
 *
 * @param image    the image, named by the Dockerfile that built it and the distribution it is built on
 * @param purl     the package URL
 * @param licenses the alternatives the package is licensed under, none when no license is known: each a license,
 *                 licenses joined by {@code AND}, or the licenses of a package whose metadata doesn't say how they
 *                 relate, separated by commas
 * @param system   whether a distribution's package manager installed the package
 */
public record ReportImagePackage(String image, String purl, List<String> licenses, boolean system) {

    private static final List<String> SYSTEM_TYPES = List.of("pkg:apk/", "pkg:deb/", "pkg:rpm/");

    public ReportImagePackage {
        licenses = List.copyOf(licenses);
    }

    /**
     * Whether a package URL names a package a distribution's package manager installs.
     *
     * @param purl the package URL
     * @return whether it names an Alpine, a Debian or an RPM package
     */
    public static boolean systemPackage(String purl) {
        return SYSTEM_TYPES.stream().anyMatch(purl::startsWith);
    }
}

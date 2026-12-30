package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck.Declaration;
import eu.ciechanowiec.airness.maven.report.evidence.LicenseText;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The license of a package another package carries.
 *
 * <p>It is the one its manifest states. Publishers strip a carried manifest down, so where it states none, or refers to
 * a file beside it, the license files there are recognized by their exact text. What neither settles, the module
 * declares under its embedded directory, as it declares an embedded Ruby gem. A package nothing settles keeps what it
 * states, which the license policy then refuses.
 *
 * @param expression  the license expression, empty when nothing states one
 * @param concluded   whether it was recognized from the text of the license files
 * @param declaration the declaration that states it, when the module's does
 * @param notices     the text of each legal file the notices quote for the package, by file name, without
 *                    an unreadable one
 */
public record CarriedLicense(
    String expression, boolean concluded, Optional<Declaration> declaration, Map<String, String> notices
) {

    /**
     * What the name of a carried package's declaration ends with, before the suffix of every declaration.
     */
    static final String KIND = ".npm";

    // Every legal file but a NOTICE, which adds to a license and is none.
    private static final Pattern NOTICE = Pattern.compile("(?i).*notice.*");
    private static final Pattern REFERENCE = Pattern.compile("(?i)see licen[cs]e in <?(?:\\./)?(?<file>[^\\s>]+)>?");

    public CarriedLicense {
        notices = Map.copyOf(
            notices.entrySet().stream().filter(notice -> !notice.getValue().isEmpty())
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue))
        );
    }

    /**
     * Settles the license of one carried package.
     *
     * @param stated   the license expression its manifest states, or empty
     * @param notices  the text of each legal file it carries, by file name
     * @param declared the declaration of it, when the module holds one
     * @return the license
     */
    static CarriedLicense of(String stated, Map<String, String> notices, Optional<Declaration> declared) {
        if (SpdxLicenses.conclusive(stated)) {
            return new CarriedLicense(stated.strip(), false, Optional.empty(), notices);
        }
        Optional<String> license = open(stated, notices) ? recognized(notices) : Optional.empty();
        return license.map(found -> new CarriedLicense(found, true, Optional.empty(), notices)).orElseGet(
            () -> new CarriedLicense(
                declared.map(Declaration::license).orElse(stated.strip()), false, declared, quoted(notices, declared)
            )
        );
    }

    // Whether the manifest leaves it to the files beside it to say what the license is.
    private static boolean open(String stated, Map<String, String> notices) {
        Matcher reference = REFERENCE.matcher(stated.strip());
        boolean referred = reference.matches() && notices.containsKey(reference.group("file"));
        return referred || stated.isBlank();
    }

    // Two license files can offer a choice or bind together, and neither says which, so every one is required.
    private static Optional<String> recognized(Map<String, String> notices) {
        List<Optional<String>> licenses = notices.entrySet().stream()
            .filter(notice -> !NOTICE.matcher(notice.getKey()).matches())
            .map(notice -> LicenseText.identifier(notice.getValue())).toList();
        boolean every = !licenses.isEmpty() && licenses.stream().allMatch(Optional::isPresent);
        return Optional.of(licenses).filter(_ -> every).map(
            found -> found.stream().flatMap(Optional::stream).distinct().sorted().collect(Collectors.joining(" AND "))
        );
    }

    /**
     * What the declaration of a carried package is named after: its name and version, or its place in its carrier where
     * it doesn't state both, so that a declaration never outlives the release whose terms someone read. Slashes are
     * written as pnpm writes them.
     *
     * @param name    the package's name
     * @param version its version, or empty
     * @param place   where it is carried
     * @return the name of the declared component
     */
    static String component(String name, String version, CarriedPlace place) {
        return written(place.released() ? name + '@' + version : place.location()) + KIND;
    }

    /**
     * Whether a declaration can belong to a package this host could not read, because its carrier is limited to other
     * platforms. One named after its place says which carrier that is, and one named after a release does not.
     *
     * @param component the name of the declared component
     * @param carriers  the shipped packages this host did not install, each as {@code <name>@<version>}
     * @return whether another platform can need it
     */
    static boolean elsewhere(String component, Collection<String> carriers) {
        boolean placed = component.indexOf('+', component.lastIndexOf('@')) >= 0;
        return placed ? carriers.stream().anyMatch(carrier -> component.startsWith(written(carrier) + '+'))
            : !carriers.isEmpty();
    }

    private static String written(String name) {
        return name.replace('/', '+');
    }

    /**
     * The path of a carried package's declaration, as a finding asks for it.
     *
     * @param component the name of the declared component
     * @return the path beneath the module
     */
    static String path(String component) {
        return ProvenanceCheck.EMBEDDED + '/' + component + ProvenanceCheck.SIDECAR;
    }

    /**
     * Whether a component a module declares under its embedded directory is a package another npm package carries.
     *
     * @param file the path the declaration is named after
     * @return whether its name says so
     */
    public static boolean declares(Path file) {
        return String.valueOf(file.getFileName()).endsWith(KIND);
    }

    /**
     * The declarations of carried packages a module holds.
     *
     * @param module the module's base directory
     * @return each complete declaration, by the component it is named after
     */
    static Map<String, Declaration> declarations(Path module) {
        if (!Files.isDirectory(module.resolve(ProvenanceCheck.EMBEDDED))) {
            return Map.of();
        }
        return ProvenanceCheck.embedded(Repository.rootFrom(module), module).stream().filter(CarriedLicense::declares)
            .flatMap(file -> ProvenanceCheck.declaration(file).stream()).collect(
                Collectors.toUnmodifiableMap(
                    declaration -> String.valueOf(declaration.file().getFileName()), Function.identity()
                )
            );
    }

    // The files the package carries, and the declaration that names its license.
    private static Map<String, String> quoted(Map<String, String> notices, Optional<Declaration> declared) {
        return Stream.concat(
            notices.entrySet().stream(), declared.stream().map(
                each -> Map.entry(each.file().getFileName() + ProvenanceCheck.SIDECAR, each.text())
            )
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}

package eu.ciechanowiec.airness.governance.artifact;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The names under which a dependency's legal and documentation files would read as the product's own.
 *
 * <p>A packaging plugin that merges dependencies into one archive copies their files without understanding them. A
 * dependency's {@code LICENSE}, {@code ThirdPartyNotices.txt} or {@code README.md} at the root of the archive, or
 * directly in its {@code META-INF}, then sits where a reader looks for the product's own, and two of them overwrite
 * each other. A legal file named after the component it belongs to, such as {@code FastDoubleParser-LICENSE}, is
 * among these names too: it says whose it is, but two releases of one library that ship it with different texts
 * still overwrite each other, and the notices carry it under its component. The names end at the legal word, so
 * that the notices file and the product license the harness generates, {@code THIRD-PARTY-NOTICES.txt} and
 * {@code PRODUCT-LICENSE.txt}, are not among them.
 *
 * <p>The names are written as the shade plugin reads its filter patterns, which match each case form on its own and
 * a {@code *} within one directory, so each word is written in each case it is published in. The same patterns are
 * what the inherited shade configuration excludes and what the archive check refuses, so the two cannot disagree.
 */
@UtilityClass
public final class ForeignFiles {

    /**
     * The directory whose own files are read as the product's besides those at the archive root.
     */
    public static final String META = "META-INF/";

    /*
     * Legal files: license, notice, copying and copyright texts, the leftovers of a dependency's own notices, the
     * files some libraries name after the license they hold, and the license and notice files named after a
     * component, such as Jackson's FastDoubleParser-LICENSE.
     */
    private static final List<String> LEGAL = List.of(
        "LICENSE*", "License*", "license*", "LICENCE*", "Licence*", "licence*",
        "NOTICE*", "Notice*", "notice*", "COPYING*", "Copying*", "copying*",
        "COPYRIGHT*", "Copyright*", "copyright*", "LEGAL*", "Legal*", "legal*",
        "THIRD-PARTY.*", "THIRD-PARTY-LICENSE*", "THIRD_PARTY*", "ThirdParty*", "Third-Party*", "third-party*",
        "third_party*", "thirdparty*", "DEPENDENCIES*", "AL2.0", "ASL2.0", "LGPL2.1", "BSDL",
        "*-LICENSE", "*-License", "*-license", "*-LICENCE", "*-Licence", "*-licence",
        "*-NOTICE", "*-Notice", "*-notice"
    );

    /*
     * Documentation and build records of a library, which describe that library rather than the product.
     */
    private static final List<String> DOCUMENTATION = List.of(
        "*.md", "*.markdown", "*.rst", "README*", "Readme*", "readme*", "CHANGELOG*", "Changelog*", "changelog*",
        "CHANGES*", "HISTORY*", "AUTHORS*", "CONTRIBUTORS*", "about.html", "GIT_COMMIT_ID"
    );

    private static final List<Pattern> LEGAL_NAMES = LEGAL.stream().map(ForeignFiles::compiled).toList();

    private static final List<Pattern> FOREIGN_PATHS = excludes().stream().map(ForeignFiles::compiled).toList();

    private static final List<Pattern> LEGAL_PATHS = located(LEGAL).map(ForeignFiles::compiled).toList();

    /**
     * Gives the shade filter patterns that leave these files out, at the archive root and directly in
     * {@code META-INF}, in the order the inherited configuration writes them.
     *
     * @return the patterns
     */
    public static List<String> excludes() {
        return located(Stream.concat(LEGAL.stream(), DOCUMENTATION.stream()).toList()).toList();
    }

    /**
     * Tells whether an archive entry is a legal or documentation file at a path where it reads as the product's.
     *
     * @param entry the archive entry name
     * @return whether the entry is one of these names at the archive root or directly in {@code META-INF}
     */
    public static boolean foreign(String entry) {
        return FOREIGN_PATHS.stream().anyMatch(pattern -> pattern.matcher(entry).matches());
    }

    /**
     * Tells whether an archive entry is a legal file at a path where it reads as the product's.
     *
     * @param entry the archive entry name
     * @return whether the entry is a legal file at the archive root or directly in {@code META-INF}
     */
    public static boolean legal(String entry) {
        return LEGAL_PATHS.stream().anyMatch(pattern -> pattern.matcher(entry).matches());
    }

    /**
     * Tells whether a file name, wherever it stands, is the name of a legal file, which is where a dependency keeps
     * the texts its notices are read from.
     *
     * @param name the file name, without its directory
     * @return whether the name is a legal file name
     */
    public static boolean legalName(String name) {
        return LEGAL_NAMES.stream().anyMatch(pattern -> pattern.matcher(name).matches());
    }

    private static Stream<String> located(List<String> names) {
        return Stream.concat(names.stream(), names.stream().map(name -> META + name));
    }

    /*
     * The pattern as the shade plugin applies it: case-sensitive, with * matching within one directory.
     */
    private static Pattern compiled(String glob) {
        return Pattern.compile(
            Stream.of(glob.split("\\*", -1)).map(Pattern::quote).collect(Collectors.joining("[^/]*"))
        );
    }
}

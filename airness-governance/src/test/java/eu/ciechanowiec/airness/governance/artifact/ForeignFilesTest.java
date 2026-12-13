package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/**
 * The names under which a dependency's legal and documentation files would read as the product's own, as found in
 * real repackaged archives, and the names that must survive repackaging.
 */
class ForeignFilesTest {

    private static final List<String> LEGAL = List.of(
        "LICENSE", "LICENSE.txt", "META-INF/LICENSE", "META-INF/LICENSE.md", "META-INF/LICENSE.RUBY",
        "META-INF/LICENCE", "license.html", "License.txt", "NOTICE", "META-INF/NOTICE.txt", "notice.md",
        "META-INF/COPYING", "COPYING.LESSER", "COPYRIGHT", "META-INF/LEGAL", "THIRD-PARTY.txt",
        "THIRD-PARTY-LICENSE-BSD", "ThirdPartyNotices.txt", "third-party-licenses.txt", "META-INF/DEPENDENCIES",
        "META-INF/AL2.0", "META-INF/ASL2.0", "META-INF/LGPL2.1", "META-INF/BSDL", "META-INF/FastDoubleParser-LICENSE",
        "META-INF/FastDoubleParser-ThirdParty-LICENSE", "META-INF/Schubfach-LICENSE", "Library-License",
        "library-licence", "META-INF/library-NOTICE", "library-notice"
    );

    private static final List<String> DOCUMENTATION = List.of(
        "README.md", "README", "README.txt", "Readme.markdown", "readme.rst", "Privacy.md", "SECURITY.md",
        "CHANGELOG", "CHANGES.txt", "HISTORY.txt", "AUTHORS", "CONTRIBUTORS.txt", "about.html", "GIT_COMMIT_ID",
        "META-INF/README.md", "META-INF/CHANGES"
    );

    /*
     * The notices the harness generates, the product's own license file, a library's files inside a directory of
     * their own, and the resources libraries load from the root.
     */
    private static final List<String> KEPT = List.of(
        "META-INF/THIRD-PARTY-NOTICES.txt", "META-INF/PRODUCT-LICENSE.txt", "THIRD-PARTY-NOTICES.txt",
        "PRODUCT-LICENSE.txt", "META-INF/FastDoubleParser/LICENSE", "gems/library/README.md",
        "META-INF/licenses/library.txt",
        "META-INF/maven/org.sample/library/pom.properties", "META-INF/services/java.sql.Driver", "en-token.bin",
        "jsv-messages.properties", "leap_second_dates.csv", "META-INF/MANIFEST.MF", "org/sample/License.class",
        "META-INF/jruby.home/lib/ruby/LEGAL"
    );

    @Test
    void readsEachLegalFileAtTheRootOrDirectlyInMetaInfAsForeign() {
        assertEquals(List.of(), missed(LEGAL, ForeignFiles::legal));
        assertEquals(List.of(), missed(LEGAL, ForeignFiles::foreign));
    }

    @Test
    void readsEachDocumentationFileAtTheRootOrDirectlyInMetaInfAsForeignButNotLegal() {
        assertEquals(List.of(), missed(DOCUMENTATION, ForeignFiles::foreign));
        assertEquals(DOCUMENTATION, missed(DOCUMENTATION, ForeignFiles::legal));
    }

    @Test
    void leavesTheProductsOwnAndEveryOtherFileAlone() {
        assertEquals(KEPT, missed(KEPT, ForeignFiles::foreign));
    }

    @Test
    void writesEveryPatternAtTheRootAndDirectlyInMetaInf() {
        List<String> excludes = ForeignFiles.excludes();
        assertEquals(
            excludes.subList(0, excludes.size() / 2).stream().map(name -> ForeignFiles.META + name).toList(),
            excludes.subList(excludes.size() / 2, excludes.size())
        );
    }

    @Test
    void readsALegalFileNameWhereverItStands() {
        assertEquals(
            List.of(), missed(
                List.of("AL2.0", "ThirdPartyNotices.txt", "LICENSE-junit.txt", "COPYING", "FastDoubleParser-LICENSE"),
                ForeignFiles::legalName
            )
        );
    }

    @Test
    void readsNoOtherFileNameAsALegalOne() {
        List<String> others = List.of(
            "README.md", "library.txt", "PRODUCT-LICENSE.txt", "THIRD-PARTY-NOTICES.txt", "Schubfach-README"
        );
        assertEquals(others, missed(others, ForeignFiles::legalName));
    }

    // The names the predicate does not accept, in their order.
    private static List<String> missed(List<String> names, Predicate<String> accepted) {
        return names.stream().filter(accepted.negate()).toList();
    }
}

package eu.ciechanowiec.airness.governance.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Verdicts;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies that no edit denial names a file the harness pins or a generator writes, and that every other one
 * stays.
 */
class OwnedFileDenialTest {

    private static final List<String> OWNED = List.of(
        "**/gen/**", ".editorconfig", "web/src/generated/**", "web/src/app/(site)/**", "web/src/migrations/*"
    );

    @Test
    void namesEverySpellingOfADenialOfAnOwnedFile() {
        List<String> deny = List.of(
            "Edit(.editorconfig)", "Edit(/.editorconfig)", "Edit(./.editorconfig)", "Edit(web/src/generated/**)"
        );
        assertEquals(deny, Verdicts.offences(new OwnedFileDenial(OWNED, deny).findings(), "Edit denials of files"));
    }

    @Test
    void namesADenialWrittenTwiceOnce() {
        OwnedFileDenial denial = new OwnedFileDenial(OWNED, List.of("Edit(.editorconfig)", "Edit(.editorconfig)"));
        assertEquals(List.of("Edit(.editorconfig)"), denial.rules());
    }

    @Test
    void namesADenialOfOneFileAnOwnedGlobCovers() {
        List<String> deny = List.of(
            "Edit(web/src/generated/routes.ts)", "Edit(/web/src/generated/api/client.ts)",
            "Edit(./web/src/migrations/20260101_init.json)", "Edit(web/src/app/(site)/admin/importMap.js)",
            "Edit(web/src/app/(site)/admin/[[...segments]]/page.tsx)"
        );
        assertEquals(deny, new OwnedFileDenial(OWNED, deny).rules());
    }

    @Test
    void leavesAWiderPatternThanAnOwnedGlobAlone() {
        List<String> deny = List.of("Edit(**/*.ts)", "Edit(web/src/migrations/**)", "Edit(web/src/**)");
        assertEquals(List.of(), new OwnedFileDenial(OWNED, deny).rules());
    }

    @Test
    void leavesADenialOutsideTheRepositoryAlone() {
        List<String> deny = List.of("Edit(//.editorconfig)", "Edit(//srv/gen/a.ts)", "Edit(~/gen/a.ts)");
        assertEquals(List.of(), new OwnedFileDenial(OWNED, deny).rules());
    }

    @Test
    void leavesTheRulesOfTheProjectAlone() {
        List<String> deny = List.of(
            "Edit(notes.txt)", "Edit(web/.editorconfig)", "Edit(web/**)", "Read(.env)", "Bash(rm *)"
        );
        assertTrue(
            Verdicts.clean(new OwnedFileDenial(OWNED, deny).findings()),
            "another file, a wider pattern and another tool are the project's to deny"
        );
    }
}

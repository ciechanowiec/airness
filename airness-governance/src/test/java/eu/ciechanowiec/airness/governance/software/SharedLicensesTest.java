package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SharedLicensesTest {

    private static final String GRANT = """
        Permission is hereby granted, free of charge, to any person obtaining a copy
        of this software, to deal in it without restriction.""";
    private static final String FIRST = "a";
    private static final String SECOND = "b";
    private static final String ONE_LINE
        = "Permission is hereby granted, free of charge, to any person obtaining a copy "
            + "of this software, to deal in it without restriction.";

    @Test
    void printsATextOnceWithTheNoticesThatDiffer() {
        List<SharedLicense> texts = SharedLicenses.of(
            List.of(
                file(FIRST, "MIT License\n\nCopyright (c) 2020 Ada\n\n" + GRANT),
                file(SECOND, "MIT License\r\n\r\nCopyright (c) 2021 Bo\r\n\r\n" + GRANT.replace("\n", "\r\n")),
                file("c", "MIT License\n\nCopyright (c) 2020 Ada\n\n" + GRANT), file("d", "Another text.")
            )
        );
        assertEquals(2, texts.size());
        SharedLicense shared = texts.getFirst();
        assertEquals("MIT License\n\n" + ONE_LINE, shared.body());
        assertEquals(
            List.of(
                new SharedLicense.Owner(List.of("Copyright (c) 2020 Ada"), List.of(FIRST, "c")),
                new SharedLicense.Owner(List.of("Copyright (c) 2021 Bo"), List.of(SECOND))
            ), shared.owners()
        );
        assertFalse(shared.shared());
    }

    @Test
    void keepsANoticeEveryComponentSharesInTheText() {
        String common = "Copyright 2019 The Authors\n";
        List<SharedLicense> texts = SharedLicenses.of(
            List.of(
                file(FIRST, common + "Copyright 2020 Ada\n\nFree."), file(SECOND, common + "Copyright 2021 Bo\n\nFree.")
            )
        );
        assertEquals("Copyright 2019 The Authors\n\nFree.", texts.getFirst().body());
        assertTrue(texts.getFirst().shared());
        assertEquals(List.of("Copyright 2020 Ada"), texts.getFirst().owners().getFirst().notice());
    }

    @Test
    void readsATitleThatNamesTheComponentAsItsOwnLine() {
        List<SharedLicense> texts = SharedLicenses.of(
            List.of(
                new LicenseFile(FIRST, "@scope/a", "Licenses of @scope/a\n\nFree."),
                new LicenseFile(SECOND, "@scope/b", "Licenses of @scope/b\n\nFree.")
            )
        );
        assertEquals(1, texts.size());
        assertEquals(List.of("Licenses of @scope/a"), texts.getFirst().owners().getFirst().notice());
    }

    @Test
    void leavesAMentionOfCopyrightInsideASentenceInTheText() {
        String text = "You must keep this line:\nCopyright 2020 Ada\nin every copy.";
        assertEquals(text, SharedLicenses.of(List.of(file(FIRST, text))).getFirst().body());
    }

    @Test
    void joinsFilesThatDifferInTheirLineBreaksAlone() {
        List<SharedLicense> texts = SharedLicenses.of(
            List.of(file(FIRST, "Copyright 2020 Ada\n\n" + GRANT), file(SECOND, "Copyright 2020 Ada\n\n" + ONE_LINE))
        );
        assertEquals(1, texts.size());
        assertEquals(
            List.of(List.of(FIRST, SECOND)), texts.getFirst().owners().stream().map(SharedLicense.Owner::references)
                .toList()
        );
    }

    @Test
    void printsTheNoticesApartWhenTheTextsWouldOtherwiseDiffer() {
        List<SharedLicense> texts = SharedLicenses.of(
            List.of(
                file(FIRST, "Copyright 2019 All\n\nFree.\n\nCopyright 2020 Ada"),
                file(SECOND, "Copyright 2021 Bo\n\nFree.\n\nCopyright 2019 All")
            )
        );
        assertEquals("Free.", texts.getFirst().body());
        assertFalse(texts.getFirst().shared(), "the shared notice stands in different places");
    }

    private static LicenseFile file(String reference, String text) {
        return new LicenseFile(reference, reference, text);
    }
}

package eu.ciechanowiec.airness.governance.content;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class EncodingCheckTest {

    private static final String UNDECODABLE = "not UTF-8";

    private static List<String> offences(Path root) {
        return Verdicts.offences(new EncodingCheck(root).findings(), UNDECODABLE);
    }

    @Test
    void namesATextFileSavedInALegacyEncodingWithTheOffsetOfItsFirstForeignByte() {
        byte[] properties = "greeting=Grüße\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] notes = "# Notes\n\nCafé here.\n".getBytes(Charset.forName("windows-1252"));
        Path root = new GitFixture("encoding-legacy")
            .write("src/main/resources/messages_de.properties", properties)
            .write("docs/notes.md", notes)
            .write("README.md", "# Readme\n\nGrüße, café.\n")
            .root();
        assertEquals(
            List.of(
                "docs/notes.md: not UTF-8 at byte 12", "src/main/resources/messages_de.properties: not UTF-8 at byte 11"
            ),
            offences(root).stream().sorted().toList()
        );
    }

    @Test
    void passesABinaryFileByItsSuffixOrItsNulByte() {
        byte[] foreign = {(byte) 0xFF, (byte) 0xFE, 'a'};
        byte[] nul = {'a', 0, (byte) 0xFF};
        Path root = new GitFixture("encoding-binary")
            .write("assets/logo.PNG", foreign)
            .write("fonts/body.woff", foreign)
            .write("data/blob.dat", nul)
            .root();
        assertEquals(List.of(), offences(root));
        assertEquals(3, new EncodingCheck(root).scanned(), "every file was read, and none reported");
    }

    @Test
    void findsASequenceCutOffAtTheEndOfTheFile() {
        byte[] cut = {'a', (byte) 0xC3};
        assertEquals(OptionalInt.of(1), EncodingCheck.malformedAt(cut));
        assertEquals(
            OptionalInt.empty(), EncodingCheck.malformedAt("ü".repeat(10_000).getBytes(StandardCharsets.UTF_8))
        );
    }
}

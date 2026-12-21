package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Audio, video, WebAssembly, fonts and character maps are binary to the editorconfig check, which reads them without
// changing a byte, while ordinary text still needs its final newline, unless a generator owns the file.
@Tag("repository")
@ResourceLock("repository")
class BinaryFormattingTest {

    private static final String RESOURCES = "src/main/resources/";
    private static final String EDITORCONFIG = "airness:editorconfig";

    // A file a generator owns is written as the generator writes it, without the final newline the style asks for.
    private static final String NOTES = "Readable notes";
    private static final String GENERATED = "Generated notes";

    @Test
    void audioVideoWebAssemblyFontsAndCharacterMapsAreBinary() {
        assertEquals(0, Run.BINARY.status(), Run.BINARY::toString);
    }

    @Test
    void checkingAudioPreservesItsExactBytes() {
        assertTrue(Run.AUDIO_KEPT, "the WAV fixture changed");
    }

    @Test
    void checkingPreservesModuleWasmBytes() {
        assertTrue(Run.WASM_KEPT, "the binary fixture changed");
    }

    @Test
    void checkingPreservesFontPfbBytes() {
        assertTrue(Run.FONT_KEPT, "the binary fixture changed");
    }

    @Test
    void checkingPreservesMapBcmapBytes() {
        assertTrue(Run.MAP_KEPT, "the binary fixture changed");
    }

    @Test
    void checkingPreservesToneMp3Bytes() {
        assertTrue(Run.TONE_KEPT, "the binary fixture changed");
    }

    @Test
    void checkingPreservesClipMovBytes() {
        assertTrue(Run.CLIP_KEPT, "the binary fixture changed");
    }

    @Test
    void ordinaryTextStillNeedsItsFinalNewline() {
        assertEquals(1, Run.TEXT.status(), Run.TEXT::toString);
    }

    @Test
    void theTextFileIsTheOffendingFile() {
        assertTrue(Run.TEXT.matches("notes[.]txt.*insert_final_newline"), Run.TEXT::toString);
    }

    @Test
    void aGeneratedFileIsLeftToItsGenerator() {
        assertFalse(Run.TEXT.matches("generated[.]txt"), Run.TEXT::toString);
    }

    @Test
    void binariesStayOutsideTheTextFinding() {
        assertFalse(
            Run.TEXT.matches("silence[.]wav@|module[.]wasm@|font[.]pfb@|map[.]bcmap@|tone[.]mp3@|clip[.]mov@"),
            Run.TEXT::toString
        );
    }

    /**
     * The builds every test reads, with the comparison of each binary right after the first build, run once and in
     * this order when the first test reaches them.
     */
    private static final class Run {

        private static final Path AUDIO = Harness.fixture("silence.wav");
        private static final Path DOCUMENTS = Harness.fixture("document-binaries");
        private static final Path MEDIA = Harness.fixture("media-binaries");
        private static final Consumer CONSUMER = Consumer.copy("audio-formatting")
            .copyFrom(AUDIO, RESOURCES + "silence.wav")
            .copyFrom(DOCUMENTS.resolve("module.wasm"), RESOURCES + "module.wasm")
            .copyFrom(DOCUMENTS.resolve("font.pfb"), RESOURCES + "font.pfb")
            .copyFrom(DOCUMENTS.resolve("map.bcmap"), RESOURCES + "map.bcmap")
            .copyFrom(MEDIA.resolve("tone.mp3"), RESOURCES + "tone.mp3")
            .copyFrom(MEDIA.resolve("clip.mov"), RESOURCES + "clip.mov");
        private static final Execution BINARY = CONSUMER.maven("audio_binary", EDITORCONFIG);
        private static final boolean AUDIO_KEPT = kept(AUDIO);
        private static final boolean WASM_KEPT = kept(DOCUMENTS.resolve("module.wasm"));
        private static final boolean FONT_KEPT = kept(DOCUMENTS.resolve("font.pfb"));
        private static final boolean MAP_KEPT = kept(DOCUMENTS.resolve("map.bcmap"));
        private static final boolean TONE_KEPT = kept(MEDIA.resolve("tone.mp3"));
        private static final boolean CLIP_KEPT = kept(MEDIA.resolve("clip.mov"));
        private static final Execution TEXT = CONSUMER.write(RESOURCES + "notes.txt", NOTES)
            .write(RESOURCES + "generated.txt", GENERATED)
            .maven("audio_text", EDITORCONFIG, "-Dairness.generated.files=src/main/resources/generated.txt");

        private static boolean kept(Path source) {
            return ConsumerSteps.sameContent(source, CONSUMER.directory().resolve(RESOURCES + source.getFileName()));
        }
    }
}

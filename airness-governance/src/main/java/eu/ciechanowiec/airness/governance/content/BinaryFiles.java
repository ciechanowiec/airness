package eu.ciechanowiec.airness.governance.content;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import lombok.experimental.UtilityClass;

/**
 * The files whose role is binary, which carry bytes rather than text and so have no character encoding to check.
 *
 * <p>A file is binary when its name ends in a suffix of a binary format, or when it holds a NUL byte, which no text
 * file does. The suffixes are those {@code airness-parent} excludes from the editorconfig check by file role, which a
 * test keeps in step, and the binary formats that check's linter passes over of its own accord.
 */
@UtilityClass
final class BinaryFiles {

    /**
     * The suffixes of binary formats, in lower case and without the dot.
     */
    static final Set<String> SUFFIXES = Set.of(
        // Excluded from the editorconfig check by file role in airness-parent.
        "png", "ttf", "docx", "webp", "avif", "woff2", "otf", "mp4", "webm", "wav", "wasm", "pfb", "bcmap", "jpeg",
        "heic", "heif", "psd", "svgz", "mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wma", "mov", "m4v", "avi",
        "mkv", "wmv", "flv", "tgz", "bz2", "xz", "7z", "zst", "dylib",
        // Passed over by the editorconfig linter of its own accord.
        "jpg", "gif", "ico", "bmp", "tif", "tiff", "woff", "eot", "pdf", "zip", "gz", "tar", "jar", "war", "ear",
        "class", "so", "dll", "exe", "bin", "xlsx", "pptx", "odt", "ods", "odp", "keystore", "jks", "p12", "pfx", "der"
    );

    /**
     * Whether a file's role is binary.
     *
     * @param file  the file
     * @param bytes its content
     * @return whether its suffix names a binary format or its content holds a NUL byte
     */
    static boolean binary(Path file, byte[] bytes) {
        String name = String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        boolean binaryName = dot >= 0 && SUFFIXES.contains(name.substring(dot + 1));
        return binaryName || holdsNul(bytes);
    }

    private static boolean holdsNul(byte[] bytes) {
        for (byte value : bytes) {
            if (value == 0) {
                return true;
            }
        }
        return false;
    }
}

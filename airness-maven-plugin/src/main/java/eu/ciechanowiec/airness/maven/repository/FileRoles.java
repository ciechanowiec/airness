package eu.ciechanowiec.airness.maven.repository;

import java.util.List;
import java.util.stream.Stream;
import org.codehaus.plexus.util.SelectorUtils;
import org.ec4j.lint.api.Constants;

/**
 * The committable files the {@code .editorconfig} style does not govern, by the role they play: binaries a linter
 * would read as text, data whose format is a tab, and what a tool writes.
 *
 * <p>The patterns are Ant patterns, matched against the path from the working tree root written with forward
 * slashes, the form the EditorConfig linters' own list of non-source files is written in. The editorconfig check
 * exempts that list as well, as the Maven plugin around those linters did. The indentation check exempts only the
 * roles stated here, because it reads a file as text only when it decodes as text.
 *
 * <p>Every suffix here is stated even where the linters' list already names it, because a list carried by a
 * dependency can change underneath this one, and a policy worth having is stated where it is enforced.
 */
final class FileRoles {

    private static final String SEPARATOR = "/";

    private static final List<String> ROLES = List.of(
        // What a build writes, and the packages a package manager installs, when a project commits them anyway.
        "**/target/**",
        "**/node_modules/**",
        // The metadata of an IDE, which writes it in its own style.
        ".idea/**",
        // Pictures, among them the newer formats the linters' list postdates, which it would read as text and
        // report every carriage return in as a line ending to repair.
        "**/*.png", "**/*.webp", "**/*.avif", "**/*.jpeg", "**/*.heic", "**/*.heif", "**/*.psd", "**/*.svgz",
        // Fonts: the ones the web ships and the ones a designer hands over.
        "**/*.ttf", "**/*.woff2", "**/*.otf",
        // Documents, WebAssembly, binary Type 1 fonts and compressed character maps, which carry bytes, not lines.
        "**/*.docx", "**/*.wasm", "**/*.pfb", "**/*.bcmap",
        // Encoded sound: samples rather than lines, and none of them a line ending.
        "**/*.wav", "**/*.mp3", "**/*.m4a", "**/*.aac", "**/*.ogg", "**/*.oga", "**/*.opus", "**/*.flac",
        "**/*.wma",
        // Moving pictures.
        "**/*.mp4", "**/*.webm", "**/*.mov", "**/*.m4v", "**/*.avi", "**/*.mkv", "**/*.wmv", "**/*.flv",
        // Compressed archives and a loadable object.
        "**/*.tgz", "**/*.bz2", "**/*.xz", "**/*.7z", "**/*.zst", "**/*.dylib",
        // Tab-separated data: a tab is the format there, not an indentation choice.
        "**/*.tsv"
    );

    private final List<String> patterns;

    private FileRoles(List<String> patterns) {
        this.patterns = List.copyOf(patterns);
    }

    /**
     * The roles the indentation check exempts.
     *
     * @return the roles stated here
     */
    static FileRoles indented() {
        return new FileRoles(ROLES);
    }

    /**
     * The roles the editorconfig check exempts: those stated here and the non-source files the linters name.
     *
     * @return both lists, the ones stated here first
     */
    static FileRoles linted() {
        return new FileRoles(Stream.concat(ROLES.stream(), Constants.DEFAULT_EXCLUDES.stream()).distinct().toList());
    }

    /**
     * The patterns of the exempt roles, which a caller logs so the reach of a clean verdict is on the record.
     *
     * @return the patterns
     */
    List<String> patterns() {
        return this.patterns;
    }

    /**
     * Whether a role covers a path.
     *
     * @param relative the path from the working tree root, written with forward slashes
     * @return whether some pattern matches it
     */
    boolean exempts(String relative) {
        return this.patterns.stream().anyMatch(pattern -> SelectorUtils.matchPath(pattern, relative, SEPARATOR, true));
    }
}

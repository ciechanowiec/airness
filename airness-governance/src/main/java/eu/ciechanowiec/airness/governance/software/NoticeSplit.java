package eu.ciechanowiec.airness.governance.software;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * A license file split into its text and the lines that name its own component or copyright owner.
 *
 * @param lines the lines of the file
 * @param own   the indexes of the lines that belong to this component alone
 */
record NoticeSplit(List<String> lines, Set<Integer> own) {

    private static final Pattern COPYRIGHT = Pattern.compile(
        "^\\s*(?:(?:Copyright|COPYRIGHT)\\b(?=.*(?:\\(c\\)|\\x{A9}|\\b\\d{4}\\b))"
            + "|(?:\\([cC]\\)|\\x{A9})\\s*(?:Copyright\\b|\\d{4}\\b)"
            + "|Copyright (?!Notice|License|Holder|Owner)[A-Z][a-z]).*$"
    );
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");

    NoticeSplit {
        lines = List.copyOf(lines);
        own = Set.copyOf(own);
    }

    /**
     * Splits a file. A notice counts only at the start of a paragraph, because a license can mention one in a sentence.
     *
     * @param text  the file
     * @param names the names of the components that ship it, one of which a title can hold
     * @return the split file
     */
    static NoticeSplit of(String text, Collection<String> names) {
        List<String> lines = List.of(text.split("\n", -1));
        IntStream title = IntStream.range(0, lines.size()).filter(index -> !lines.get(index).isBlank()).limit(1)
            .filter(
                index -> names.stream().filter(name -> name.indexOf('/') >= 0).anyMatch(lines.get(index)::contains)
            );
        return new NoticeSplit(
            lines, Stream.concat(announced(lines).stream(), title.boxed()).collect(Collectors.toUnmodifiableSet())
        );
    }

    // One pass from the top, in which a notice below another one belongs to the same paragraph.
    private static Set<Integer> announced(List<String> lines) {
        Set<Integer> notices = new HashSet<>();
        for (int index = 0; index < lines.size(); index++) {
            if (opening(lines, notices, index) && COPYRIGHT.matcher(lines.get(index)).matches()) {
                notices.add(index);
            }
        }
        return notices;
    }

    private static boolean opening(List<String> lines, Set<Integer> notices, int index) {
        return index == 0 || lines.get(index - 1).isBlank() || notices.contains(index - 1);
    }

    /**
     * The notices.
     *
     * @return the lines that belong to the component alone
     */
    List<String> notices() {
        return this.own.stream().sorted().map(this.lines::get).map(String::strip).toList();
    }

    /**
     * The text without the notices.
     *
     * @return the text without its hard wraps
     */
    String body() {
        List<String> kept = new ArrayList<>();
        IntStream.range(0, this.lines.size()).filter(index -> !this.own.contains(index)).mapToObj(this.lines::get)
            .forEach(kept::add);
        return UnwrappedText.of(BLANK_LINES.matcher(String.join("\n", kept)).replaceAll("\n\n"));
    }

    /**
     * What makes two texts the same: every character but the white space.
     *
     * @return the key
     */
    String key() {
        return SPACES.matcher(this.body()).replaceAll("");
    }

    /**
     * Leaves the given notices in the text.
     *
     * @param shared notices that every component of the text shares
     * @return the file split without them
     */
    NoticeSplit keeping(Collection<String> shared) {
        return new NoticeSplit(
            this.lines, this.own.stream().filter(index -> !shared.contains(this.lines.get(index).strip()))
                .collect(Collectors.toUnmodifiableSet())
        );
    }
}

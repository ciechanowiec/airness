package eu.ciechanowiec.airness.governance.bytecode;

import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.java.JavaCode;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The words the code of every source file of a build writes, outside its comments and string literals, by the
 * package and name of the file.
 *
 * <p>A class file keeps no trace of some uses: the compiler copies a constant into the class that reads it, and keeps
 * no annotation of source retention. A source that writes a class's name may be such a use, so a rule that would
 * report a class for where the build uses it asks the sources too, and holds back where they disagree.
 */
final class SourceWords {

    private static final Pattern WORD = Pattern.compile("[A-Za-z_$][\\w$]*");

    private final List<Source> files;

    private SourceWords(List<Source> files) {
        this.files = List.copyOf(files);
    }

    /**
     * Reads every Java source under the given roots.
     *
     * @param roots the source roots
     * @return the words of each source
     */
    static SourceWords under(Collection<Path> roots) {
        return new SourceWords(
            roots.stream().distinct().flatMap(
                root -> ModuleOutput.files(root, ".java").stream().map(
                    file -> new Source(
                        root.relativize(file.getParent()).toString().replace('\\', '/'),
                        String.valueOf(file.getFileName()), words(file)
                    )
                )
            ).toList()
        );
    }

    /**
     * The packages of every source but the given one whose code writes the word.
     *
     * @param word        the word, such as the simple name of a class
     * @param packageName the package of the source to leave out, in internal form
     * @param fileName    the name of the source to leave out
     * @return the packages, in internal form
     */
    Set<String> naming(String word, String packageName, String fileName) {
        return this.files.stream().filter(file -> !file.is(packageName, fileName))
            .filter(file -> file.words().contains(word)).map(Source::packageName)
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Whether the code of the given source writes any of the words.
     *
     * @param packageName the package of the source, in internal form
     * @param fileName    the name of the source
     * @param words       the words, such as the simple names of the other classes of its package
     * @return whether it writes one
     */
    boolean writesAny(String packageName, String fileName, Collection<String> words) {
        return this.files.stream().filter(file -> file.is(packageName, fileName))
            .anyMatch(file -> words.stream().anyMatch(file.words()::contains));
    }

    private static Set<String> words(Path file) {
        return Repository.readText(file).stream().map(JavaCode::blanked)
            .flatMap(code -> WORD.matcher(code).results().map(MatchResult::group))
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * One source file.
     *
     * @param packageName the directory of the source below its root, in internal form
     * @param fileName    its name
     * @param words       the words its code writes
     */
    private record Source(String packageName, String fileName, Set<String> words) {

        boolean is(String otherPackage, String otherFile) {
            return this.packageName.equals(otherPackage) && this.fileName.equals(otherFile);
        }
    }
}

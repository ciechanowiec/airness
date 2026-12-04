package eu.ciechanowiec.airness.errorprone;

import com.google.errorprone.VisitorState;
import lombok.experimental.UtilityClass;

/**
 * Answers which source set the compilation unit a check is visiting belongs to.
 */
@UtilityClass
public final class SourceSets {

    private static final String TEST_SOURCES = "/src/test/";

    /**
     * Whether the compilation unit being visited is a production source rather than a test source.
     *
     * @param state the visitor state of the compilation unit
     * @return whether its file lies outside every {@code src/test} directory
     */
    public static boolean production(VisitorState state) {
        return !state.getPath().getCompilationUnit().getSourceFile().toUri().getPath().contains(TEST_SOURCES);
    }
}

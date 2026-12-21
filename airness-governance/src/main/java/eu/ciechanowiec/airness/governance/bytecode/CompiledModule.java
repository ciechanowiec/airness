package eu.ciechanowiec.airness.governance.bytecode;

import java.nio.file.Path;
import java.util.List;

/**
 * One module of a build as the project structure check reads it: its compiled classes, the sources they were
 * compiled from, and whether the check judges it or only reads it for the uses its classes make of others.
 *
 * <p>A module outside the modules a build selects still holds callers and subclasses, so its classes are read as
 * context. Judging them too would report a module the build was not asked about, from output an earlier build left.
 *
 * @param classes     the compiled production classes, which may be absent
 * @param testClasses the compiled test classes, which count as callers and subclasses and are never judged
 * @param sources     the production and test source roots, read for the suppressions they declare and for the uses
 *                    of a constant or an annotation that the compiler leaves out of the class files
 * @param judged      whether the check reports on the module's production classes
 */
public record CompiledModule(Path classes, Path testClasses, List<Path> sources, boolean judged) {

    /**
     * Makes a defensive copy of the source roots.
     *
     * @param classes     the compiled production classes
     * @param testClasses the compiled test classes
     * @param sources     the source roots
     * @param judged      whether the check reports on the module's production classes
     */
    public CompiledModule {
        sources = List.copyOf(sources);
    }
}

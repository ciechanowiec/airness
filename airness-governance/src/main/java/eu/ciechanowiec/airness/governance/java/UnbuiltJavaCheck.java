package eu.ciechanowiec.airness.governance.java;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

/**
 * Every Java source a commit would carry is one a module of the build compiles, or data a module keeps.
 *
 * <p>The Java rules run in each module of the build and read that module's source roots, so a source no such
 * root holds is judged by none of them, and the build passes whatever it holds: the sources of a module that only
 * a profile the verification leaves inactive declares, of a module no aggregator lists, or of a directory no
 * module claims. A source under a module's resource directory is data the module reads, and one under its build
 * directory is output, so the claimed directories a caller passes include both.
 */
public final class UnbuiltJavaCheck {

    /**
     * The headline the offences are reported under.
     */
    public static final String HEADLINE = "Java sources that no module of this build compiles";

    private final List<String> unbuilt;

    /**
     * Reads the committable Java sources and keeps those no claimed directory holds.
     *
     * @param root    the working tree root
     * @param claimed the directories a module of the build compiles, keeps as data, or writes output to
     */
    public UnbuiltJavaCheck(Path root, Collection<Path> claimed) {
        Path real = Repository.real(root);
        List<Path> directories = claimed.stream().map(Repository::real).toList();
        this.unbuilt = Repository.trackedFiles(real).stream()
            .filter(file -> String.valueOf(file.getFileName()).endsWith(".java"))
            .map(Repository::real)
            .filter(file -> directories.stream().noneMatch(file::startsWith))
            .map(file -> real.relativize(file).toString().replace('\\', '/'))
            .sorted()
            .toList();
    }

    /**
     * The one rule, with one offence per source no module compiles.
     *
     * @return the verdict
     */
    public Findings findings() {
        return new Findings(
            HEADLINE, this.unbuilt.stream().map(
                source -> source + " is compiled by no module of this build, so no Airness rule judges it; move it"
                    + " into a source root of a module the build includes, or delete it"
            ).toList()
        );
    }
}

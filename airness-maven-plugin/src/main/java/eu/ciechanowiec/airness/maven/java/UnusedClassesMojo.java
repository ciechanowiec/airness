package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.bytecode.UnusedClassCheck;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * No production class of the module is left that no production entry point reaches.
 *
 * <p>It reads the module's compiled classes, so it runs once they and the files beside them are in place. A Spring
 * Boot application declares no public interface, so every class of it has to be reached from what production starts:
 * a {@code main}, a class a framework annotation or a framework interface marks, or a class a file of the module
 * names. A library's public classes are its interface, or only those of the packages its module descriptor exports.
 * The Spring Boot parent sets {@code application} for its modules, and no project setting changes it. A module whose
 * archive names a main class in its manifest, as an executable JAR built by the jar, shade or assembly plugin does,
 * is an application too: what {@code java -jar} starts is its one entry, and nobody else calls its classes.
 */
@Mojo(name = "unused-classes", defaultPhase = LifecyclePhase.PREPARE_PACKAGE, threadSafe = true)
public final class UnusedClassesMojo extends AbstractGovernanceMojo {

    /**
     * Whether the module is an application, which declares no public interface, rather than a library.
     */
    @Parameter(defaultValue = "false")
    private boolean application;

    @Override
    protected boolean applies() {
        return this.hasModuleJava();
    }

    @Override
    protected List<Findings> findings() {
        Path classes = Path.of(this.project().getBuild().getOutputDirectory());
        List<Path> sources = this.project().getCompileSourceRoots().stream().map(Path::of).toList();
        boolean executable = this.application || MainClassDeclaration.declared(this.project());
        this.getLog().info(
            executable ? "Unused classes judged as an application, whose entry points alone are roots"
                : "Unused classes judged as a library, whose public classes are roots"
        );
        return List.of(new UnusedClassCheck(classes, sources, executable).findings());
    }
}

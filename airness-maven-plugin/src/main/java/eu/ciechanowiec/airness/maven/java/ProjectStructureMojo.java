package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.bytecode.CompiledModule;
import eu.ciechanowiec.airness.governance.bytecode.ProjectStructureCheck;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.CompletionSession;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.project.MavenProject;

/**
 * The classes of the whole build are placed and shaped where their callers and subclasses say: no class only one
 * other package uses, no result no caller reads, no method only a nested class calls, no parameter every caller
 * passes the same constant, no package of exceptions alone, no abstract class nothing extends, and no deprecated
 * code the build still uses.
 *
 * <p>Most of these need a caller or a subclass in another module, so the check runs once per build, over the
 * compiled classes of every module. Each module that binds the goal records itself when the goal reaches it, and the
 * module whose record completes the set, sequentially or as the last of a parallel build, runs the check. By then
 * every module it waits for has compiled its production and test classes. A module of the build outside the ones
 * the invocation selects is read as context and not judged, so a build of a few modules still counts the callers the
 * others hold.
 */
@Mojo(name = "project-structure", defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES, threadSafe = true)
public final class ProjectStructureMojo extends AbstractGovernanceMojo {

    private static final String GOAL = "project-structure";

    /**
     * Records the module and runs only where the record completes the build's set.
     *
     * @return whether every module the goal waits for has reached it
     */
    @Override
    protected boolean applies() {
        boolean last = CompletionSession.complete(
            this.session().getRepositorySession().getData(), GOAL, this.project().getId(),
            this.judged().stream().map(MavenProject::getId).toList()
        );
        if (!last) {
            this.getLog().info("Project structure waits for the other modules of this build");
        }
        return last;
    }

    @Override
    protected List<Findings> findings() {
        Set<MavenProject> judged = this.judged();
        List<CompiledModule> modules = this.session().getAllProjects().stream()
            .map(project -> module(project, judged.contains(project))).toList();
        this.getLog().info("Project structure judges the classes of " + judged.size() + " module(s) of this build");
        return new ProjectStructureCheck(modules).findings();
    }

    // The modules of this invocation that bind the goal, and the one running it.
    private Set<MavenProject> judged() {
        return Stream.concat(
            this.session().getProjects().stream()
                .filter(project -> AirnessCoordinates.bindsGoal(project.getBuildPlugins(), GOAL)),
            Stream.of(this.project())
        ).collect(Collectors.toUnmodifiableSet());
    }

    private static CompiledModule module(MavenProject project, boolean judged) {
        return new CompiledModule(
            Path.of(project.getBuild().getOutputDirectory()), Path.of(project.getBuild().getTestOutputDirectory()),
            Stream.concat(project.getCompileSourceRoots().stream(), project.getTestCompileSourceRoots().stream())
                .map(Path::of).filter(Files::isDirectory).distinct().toList(),
            judged
        );
    }
}

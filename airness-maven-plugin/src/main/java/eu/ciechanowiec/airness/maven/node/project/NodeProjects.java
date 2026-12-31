package eu.ciechanowiec.airness.maven.node.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.CommaList;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.apache.maven.model.Plugin;
import org.jspecify.annotations.Nullable;

/**
 * The node projects one module declares in {@code airness.node.projects}.
 *
 * <p>Each entry is a directory relative to the module, and its key is that path normalized, with {@code .}
 * for the module itself. The key also names where the project's gate results go: the module itself under
 * {@code target/airness/node/module/}, any other project under {@code target/airness/node/projects/<key>/},
 * and the output of every command run there in the same place beneath {@code target/airness/node-logs/},
 * so no two projects share a result directory and no log shares a name with a result.
 *
 * @param projects the declared projects, in declaration order and without repeats
 */
public record NodeProjects(List<NodeProject> projects) {

    /**
     * The Maven property a module declares its node projects in.
     */
    public static final String PROPERTY = "airness.node.projects";
    private static final String NODE_RUN = "node-run";

    /**
     * Copies the list, so it cannot change after the declaration was read.
     *
     * @param projects the declared projects
     */
    public NodeProjects {
        projects = List.copyOf(projects);
    }

    /**
     * Reads a module's declaration.
     *
     * @param basedir  the module directory
     * @param declared the raw {@code airness.node.projects} value, absent when the module declares none
     * @return the declared projects
     */
    public static NodeProjects of(Path basedir, @Nullable String declared) {
        Path module = basedir.toAbsolutePath().normalize();
        return new NodeProjects(
            CommaList.entries(declared).stream()
                .map(entry -> NodeProject.of(module, entry))
                .distinct()
                .toList()
        );
    }

    /**
     * Which directories a declared node project owns: the directory of a declared project inside the module
     * that holds a {@code package.json}, and each member of the pnpm workspace such a project declares.
     *
     * <p>The workspace files are read once, when this is called, so a caller asks the answer about as many
     * directories as it needs.
     *
     * @return whether a directory is a declared project or a member of a declared workspace
     */
    Predicate<Path> owns() {
        List<NodeProject> inside = this.projects.stream()
            .filter(project -> !project.outside() && project.hasManifest())
            .toList();
        List<Path> directories = inside.stream().map(NodeProject::directory).toList();
        List<PnpmWorkspace> workspaces = inside.stream()
            .flatMap(project -> PnpmWorkspace.at(project.directory()).stream())
            .toList();
        return directory -> directories.contains(directory)
            || workspaces.stream().anyMatch(workspace -> workspace.holdsMember(directory));
    }

    /**
     * What the declared projects inside the module, and the members of the workspaces they root, install. A
     * {@code link:} to a directory installs nothing, as the harness package's own link to itself.
     *
     * @return the names of their direct dependencies of every kind that is installed
     */
    public Set<String> installed() {
        Predicate<Path> owned = this.owns();
        return this.projects.stream().filter(project -> !project.outside() && project.hasManifest())
            .flatMap(project -> NodeManifests.in(project.directory(), List.of()).stream())
            .map(manifest -> manifest.resolveSibling("")).filter(owned).distinct()
            .flatMap(directory -> PackageManifests.text(directory).stream()).flatMap(PackageManifests::installed)
            .filter(declared -> !declared.specifier().startsWith("link:")).map(PackageManifests.Declaration::name)
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Whether the module declares no node project, which leaves every node goal but node-projects idle.
     *
     * @return whether nothing is declared
     */
    public boolean none() {
        return this.projects.isEmpty();
    }

    /**
     * The declared projects inside the module that hold a {@code package.json} but no lockfile of their own.
     * Such a project gets no dependency installed, so not even the harness's own gates could run in it.
     *
     * @return the projects without a lockfile, in declaration order
     */
    public List<NodeProject> unlocked() {
        return this.projects.stream()
            .filter(project -> !project.outside() && project.hasManifest() && !project.hasLockfile())
            .toList();
    }

    /**
     * The declared projects inside the module whose {@code node_modules} is a symbolic link. pnpm would install through
     * it and rewrite the packages of the checkout it leads to, which a build or a developer may be using.
     *
     * @return the projects with linked dependencies, in declaration order
     */
    public List<NodeProject> linked() {
        return this.projects.stream()
            .filter(project -> !project.outside() && project.hasLinkedDependencies())
            .toList();
    }

    /**
     * The declared project an entry names, written however the declaration wrote it.
     *
     * @param basedir the module directory
     * @param entry   a directory relative to the module
     * @return the declared project, or nothing when the module does not declare it
     */
    Optional<NodeProject> find(Path basedir, String entry) {
        NodeProject wanted = NodeProject.of(basedir.toAbsolutePath().normalize(), entry.strip());
        return this.projects.stream().filter(wanted::equals).findFirst();
    }

    /**
     * The declared project node-run may run a script in, refusing what it may not run.
     *
     * <p>Only a declared project, so a frontend that gets built is always checked too, and only a script its
     * {@code package.json} declares, so the command stays where the gates and the agents read it.
     *
     * @param basedir the module directory
     * @param entry   the project directory as the execution names it
     * @param script  the script name
     * @return the declared project
     * @throws IllegalArgumentException when the directory is not declared, holds no {@code package.json}, or
     *                                  declares no such script
     */
    public NodeProject runnable(Path basedir, String entry, String script) {
        NodeProject target = this.find(basedir, entry).orElseThrow(
            () -> new IllegalArgumentException(
                entry + " is not listed in " + PROPERTY + ", and node-run builds only a declared node project, "
                    + "so every frontend it builds is checked too"
            )
        );
        if (!target.hasManifest()) {
            throw new IllegalArgumentException(target.key() + " has no package.json; fix " + PROPERTY);
        }
        if (!target.declaresScript(script)) {
            throw new IllegalArgumentException(
                "The package.json of " + target.key() + " declares no script " + script + " for node-run to run"
            );
        }
        return target;
    }

    /**
     * Whether a module binds airness:node-run, which is what keeps Node installed under {@code -DskipTests}:
     * that goal builds the frontend into the artifact, so skipping its prerequisites would ship it without one.
     *
     * @param plugins the module's build plugins
     * @return whether any execution of the Airness plugin runs node-run
     */
    public static boolean buildsWithNodeRun(Collection<Plugin> plugins) {
        return AirnessCoordinates.bindsGoal(plugins, NODE_RUN);
    }

    /**
     * One declared node project.
     *
     * @param key       the directory relative to the module, normalized, or {@code .} for the module itself
     * @param directory the absolute directory
     */
    public record NodeProject(String key, Path directory) {

        private static final String MODULE = ".";
        private static final String PARENT = "..";

        /**
         * The node project a module declares by an entry of its list, keyed by its path relative to the
         * module.
         *
         * @param module the module directory
         * @param entry  the declared directory, relative to the module
         * @return the node project
         */
        public static NodeProject of(Path module, String entry) {
            Path directory = module.resolve(entry).normalize();
            String relative = module.relativize(directory).toString().replace('\\', '/');
            return new NodeProject(relative.isEmpty() ? MODULE : relative, directory);
        }

        /**
         * Whether the declaration points outside the module, which no module-level walk can stand behind.
         *
         * @return whether the directory lies outside the module
         */
        public boolean outside() {
            return PARENT.equals(this.key) || this.key.startsWith(PARENT + '/');
        }

        /**
         * Whether the directory holds a {@code package.json}.
         *
         * @return whether it is a node project at all
         */
        public boolean hasManifest() {
            return Files.isRegularFile(this.directory.resolve(NodeManifests.MANIFEST));
        }

        /**
         * Whether the directory holds its own pnpm lockfile, which is what node-dependencies installs from.
         *
         * @return whether a lockfile is present
         */
        public boolean hasLockfile() {
            return Files.isRegularFile(this.directory.resolve(PnpmLock.NAME));
        }

        /**
         * Whether {@code node_modules} is a symbolic link rather than a directory of the project's own.
         *
         * @return whether the installed dependencies lie elsewhere
         */
        boolean hasLinkedDependencies() {
            return Files.isSymbolicLink(this.directory.resolve("node_modules"));
        }

        /**
         * Whether the project's {@code package.json} declares a script, which is all node-run will run.
         *
         * @param script the script name
         * @return whether the manifest names it among its scripts
         */
        boolean declaresScript(String script) {
            try {
                return new ObjectMapper().readTree(this.directory.resolve(NodeManifests.MANIFEST).toFile())
                    .path("scripts")
                    .path(script)
                    .isTextual();
            } catch (IOException exception) {
                throw new UncheckedIOException("Could not read the package.json of " + this.key, exception);
            }
        }

        /**
         * Where this project's gate results and evidence go.
         *
         * @param buildDirectory the module's build directory
         * @return the result directory beneath {@code airness/node} in the build directory
         */
        public Path results(Path buildDirectory) {
            return this.placed(buildDirectory.resolve("airness").resolve("node"));
        }

        /**
         * Where the output of the commands run in this project goes.
         *
         * @param buildDirectory the module's build directory
         * @return the log directory beneath {@code airness/node-logs} in the build directory
         */
        public Path logs(Path buildDirectory) {
            return this.placed(buildDirectory.resolve("airness").resolve("node-logs"));
        }

        private Path placed(Path base) {
            return MODULE.equals(this.key) ? base.resolve("module") : base.resolve("projects").resolve(this.key);
        }
    }
}

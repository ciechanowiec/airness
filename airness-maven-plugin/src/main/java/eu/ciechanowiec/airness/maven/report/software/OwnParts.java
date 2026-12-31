package eu.ciechanowiec.airness.maven.report.software;

import eu.ciechanowiec.airness.maven.node.project.DeclaredPackages;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.maven.project.MavenProject;

/**
 * What the project itself consists of, so none of it is taken for third-party software.
 *
 * @param modules  the group and artifact of every module
 * @param packages the npm package of every node project and workspace member
 */
public record OwnParts(Set<String> modules, Set<String> packages) {

    private static final String NPM = "npm";

    public OwnParts {
        modules = Set.copyOf(modules);
        packages = Set.copyOf(packages);
    }

    /**
     * Reads the parts of a project.
     *
     * @param root    the repository
     * @param reactor every module of the repository, the ones this build left out included
     * @return the parts
     */
    static OwnParts of(Path root, Collection<MavenProject> reactor) {
        List<Path> nodes = reactor.stream().flatMap(module -> NpmEvidence.directories(module).stream()).toList();
        return new OwnParts(
            reactor.stream().map(module -> module.getGroupId() + ':' + module.getArtifactId())
                .collect(Collectors.toUnmodifiableSet()),
            nodes.isEmpty() ? Set.of() : DeclaredPackages.members(root, nodes)
        );
    }

    /**
     * Whether a reference names a module.
     *
     * @param reference the reference of the SBOM
     * @return whether the project built it
     */
    boolean module(String reference) {
        return this.modules.contains(ComponentNames.of(reference).name());
    }

    /**
     * Whether a package an image holds is one of the project's own. A registry package of the same name that a lockfile
     * names is not, so only what no lockfile knows is asked about.
     *
     * @param reference the reference of the SBOM
     * @return whether it is the package of a node project or a workspace member
     */
    boolean member(String reference) {
        ComponentNames names = ComponentNames.of(reference);
        return NPM.equals(names.kind()) && this.packages.contains(names.name());
    }
}

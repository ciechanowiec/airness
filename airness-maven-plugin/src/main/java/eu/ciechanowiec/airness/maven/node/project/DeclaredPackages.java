package eu.ciechanowiec.airness.maven.node.project;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.java.JavaCode;
import eu.ciechanowiec.airness.governance.version.NamedPackage;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The direct dependencies every {@code package.json} of the declared node projects names, each with the version it
 * installs.
 *
 * <p>The members of a pnpm workspace are read with the project that roots it, and a {@code catalog:} specifier stands
 * for the version the catalog names. A peer dependency is a range its user fills, and a specifier that names another
 * protocol or a path is no version of the registry, so neither is listed.
 */
@UtilityClass
public final class DeclaredPackages {

    private static final String CATALOG = "catalog:";

    /**
     * Reads the manifests of the declared projects and of their workspace members.
     *
     * @param root     the working tree root, which the locations are named relative to
     * @param projects the directory of every declared node project
     * @return every direct dependency with an exact version, in the order of the files
     */
    public static List<NamedPackage> in(Path root, Collection<Path> projects) {
        Path real = Repository.real(root);
        List<Path> manifests = NodeManifests.manifests(Repository.trackedFiles(real));
        return projects.stream().map(Repository::real)
            .flatMap(project -> project(real, project, manifests))
            .distinct()
            .toList();
    }

    private static Stream<NamedPackage> project(Path root, Path project, Collection<Path> manifests) {
        Optional<PnpmWorkspace> workspace = PnpmWorkspace.at(project);
        Map<?, ?> settings = workspace.map(_ -> PnpmWorkspace.settings(project.resolve(PnpmWorkspace.FILE)))
            .orElseGet(Map::of);
        return manifests.stream().filter(manifest -> manifest.startsWith(project)).filter(
            manifest -> {
                Path directory = manifest.resolveSibling("");
                return project.equals(directory) || workspace.filter(held -> held.covers(directory)).isPresent();
            }
        ).flatMap(manifest -> declared(root, manifest, settings));
    }

    private static Stream<NamedPackage> declared(Path root, Path manifest, Map<?, ?> settings) {
        String text = Repository.readText(manifest).orElse("");
        String place = root.relativize(manifest).toString().replace('\\', '/') + ':';
        return PackageManifests.installed(text).flatMap(
            dependency -> resolved(dependency, settings).exact().map(
                version -> new NamedPackage(dependency.name(), version, place + line(text, dependency))
            ).stream()
        );
    }

    // The specifier, or the one a catalog names in its place.
    private static DependencySpecifier resolved(PackageManifests.Declaration dependency, Map<?, ?> settings) {
        String written = dependency.specifier();
        return new DependencySpecifier(
            written.startsWith(CATALOG)
                ? PnpmWorkspace.catalog(settings, written.substring(CATALOG.length())).getOrDefault(
                    dependency.name(), ""
                )
                : written
        );
    }

    private static int line(String text, PackageManifests.Declaration dependency) {
        Matcher declaration = Pattern.compile(
            '"' + Pattern.quote(dependency.name()) + "\"\\s*:\\s*\"" + Pattern.quote(dependency.specifier()) + '"'
        ).matcher(text);
        return JavaCode.lineOf(text, declaration.find() ? declaration.start() : 0);
    }
}

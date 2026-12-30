package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import eu.ciechanowiec.airness.maven.npm.CarriedLicense;
import eu.ciechanowiec.airness.maven.report.evidence.DownloadExecutions;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.License;
import org.apache.maven.model.Resource;
import org.apache.maven.project.MavenProject;

/**
 * The files a module's product ships whose provenance the module declares rather than a package manager.
 *
 * <p>They are the binaries committed beneath the module with a declaration beside each, named by their path in the
 * repository, and the files the module's build downloads with a declaration under its downloads directory, named by
 * the address they come from, since no path of the repository holds them, and the components a dependency embeds
 * without metadata or a license file of its own, declared under its embedded directory and named by their
 * declaration without its suffix. The declaration of a package an npm package carries is none of them, since that
 * package is named as the npm package it is. A file under the project's own license is the project's own work and is
 * left out, and so is a test fixture, which no product ships.
 */
@UtilityClass
public final class DeclaredFiles {

    /**
     * The files the module declares under a license other than its own.
     *
     * @param module the module
     * @return the committed files first, then the downloaded ones, then the embedded ones
     */
    public static List<DeclaredFile> of(MavenProject module) {
        return of(module, ownLicenses(module));
    }

    /**
     * The files the module declares under a license other than the ones of the product that ships them, which can be
     * another module's.
     *
     * @param module the module that declares the files
     * @param own    the licenses of the product
     * @return the committed files first, then the downloaded ones, then the embedded ones
     */
    public static List<DeclaredFile> of(MavenProject module, List<String> own) {
        Path base = module.getBasedir().toPath();
        Path root = Repository.rootFrom(base);
        List<Path> fixtures = module.getBuild().getTestResources().stream().map(Resource::getDirectory)
            .filter(Objects::nonNull).map(directory -> root.relativize(base.resolve(directory))).toList();
        Stream<DeclaredFile> committed = ProvenanceCheck.declared(root, base).stream()
            .filter(declaration -> !fixture(declaration.file(), fixtures)).map(
                declaration -> new DeclaredFile(
                    declaration.file().toString().replace('\\', '/'), declaration, DeclaredFile.Origin.COMMITTED,
                    root.resolve(declaration.file())
                )
            );
        Stream<DeclaredFile> downloaded = DownloadExecutions.of(module).stream().flatMap(
            download -> download.declaration().stream().map(
                declaration -> new DeclaredFile(
                    download.url(), declaration, DeclaredFile.Origin.DOWNLOADED, declaration.file()
                )
            )
        );
        // A declaration of a carried npm package names its license there, and the package is a component already.
        Stream<DeclaredFile> embedded = ProvenanceCheck.embedded(root, base).stream()
            .filter(file -> !CarriedLicense.declares(file)).flatMap(
                file -> ProvenanceCheck.declaration(file).stream().map(
                    declaration -> new DeclaredFile(
                        String.valueOf(file.getFileName()), declaration, DeclaredFile.Origin.EMBEDDED, file
                    )
                )
            );
        return Stream.of(committed, downloaded, embedded).flatMap(Function.identity())
            .filter(file -> !own.contains(file.declaration().license())).toList();
    }

    // A module of its own beneath this one keeps its fixtures in the same place, so any test tree counts.
    private static boolean fixture(Path file, List<Path> fixtures) {
        return ('/' + file.toString().replace('\\', '/')).contains("/src/test/")
            || fixtures.stream().anyMatch(file::startsWith);
    }

    /**
     * The licenses a module states, inherited from the root pom or declared beside an Airness parent, which mark a
     * declared file as the project's own work.
     *
     * @param module the module
     * @return the license names
     */
    public static List<String> ownLicenses(MavenProject module) {
        return module.getLicenses().stream().map(License::getName).filter(Objects::nonNull).toList();
    }

    /**
     * The notice component of a declared file.
     *
     * @param name        what the notices name the file by
     * @param declaration the file's declaration
     * @return the component, which quotes the declaration
     */
    public static NoticeComponent component(String name, ProvenanceCheck.Declaration declaration) {
        return new NoticeComponent(
            name, SpdxLicenses.alternatives(declaration.license()), "",
            Map.of(declaration.file().getFileName() + ProvenanceCheck.SIDECAR, declaration.text())
        );
    }
}

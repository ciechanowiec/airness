package eu.ciechanowiec.airness.maven.report.evidence;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.License;
import org.apache.maven.project.MavenProject;

/**
 * The files a module's product ships whose provenance the module declares rather than a package manager.
 *
 * <p>They are the binaries committed beneath the module with a declaration beside each, named by their path in the
 * repository, and the files the module's build downloads with a declaration under its downloads directory, named by
 * the address they come from, since no path of the repository holds them, and the components a dependency embeds
 * without metadata or a license file of its own, declared under its embedded directory and named by their
 * declaration without its suffix. A file under the project's own license is the project's own work and is left out.
 */
@UtilityClass
public final class DeclaredFiles {

    /**
     * The notice components of the files the module declares.
     *
     * @param module the module
     * @return the committed files first, then the downloaded ones, then the embedded ones
     */
    public static List<NoticeComponent> components(MavenProject module) {
        Path base = module.getBasedir().toPath();
        Path root = Repository.rootFrom(base);
        // A module states the project's license, inherited from the root pom or declared beside an Airness parent.
        List<String> own = module.getLicenses().stream().map(License::getName).filter(Objects::nonNull).toList();
        Stream<NoticeComponent> committed = ProvenanceCheck.declared(root, base).stream()
            .filter(declaration -> !own.contains(declaration.license()))
            .map(declaration -> component(declaration.file().toString().replace('\\', '/'), declaration));
        Stream<NoticeComponent> downloaded = DownloadExecutions.of(module).stream().flatMap(
            download -> download.declaration().filter(declaration -> !own.contains(declaration.license()))
                .map(declaration -> component(download.url(), declaration)).stream()
        );
        Stream<NoticeComponent> embedded = ProvenanceCheck.embedded(root, base).stream().flatMap(
            file -> ProvenanceCheck.declaration(file).filter(declaration -> !own.contains(declaration.license()))
                .map(declaration -> component(String.valueOf(file.getFileName()), declaration)).stream()
        );
        return Stream.of(committed, downloaded, embedded).flatMap(Function.identity()).toList();
    }

    private static NoticeComponent component(String name, ProvenanceCheck.Declaration declaration) {
        return new NoticeComponent(
            name, SpdxLicenses.alternatives(declaration.license()), "",
            Map.of(declaration.file().getFileName() + ProvenanceCheck.SIDECAR, declaration.text())
        );
    }
}

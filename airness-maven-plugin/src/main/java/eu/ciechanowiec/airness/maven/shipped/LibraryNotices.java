package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.JarPackaging;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;

/**
 * The license details of the third-party files a module packs into its own archive.
 *
 * <p>Each packed file gets its declaration beside it, so the archive says itself what the file is, whoever reads it
 * later. A library, which embeds none of its dependencies, also gets notices of its own that cover only what it packs:
 * those files and the npm packages its node projects ship. They lie in a directory named after the library,
 * {@code META-INF/licenses/<group>.<artifact>/}, so an archive that shades the library carries them on as what they
 * are, beside its own notices rather than in their place.
 *
 * @param module the module
 * @param output the module's compiled output, which its archive packs whole
 */
record LibraryNotices(MavenProject module, Path output) {

    private static final String DIRECTORY = "META-INF/licenses/";

    /**
     * The directory of a library's notices in its archive.
     *
     * @param module the library
     * @return the directory, with a trailing slash
     */
    static String directory(MavenProject module) {
        return directory(module.getGroupId(), module.getArtifactId());
    }

    /**
     * The directory of a library's notices in its archive.
     *
     * @param library the library's artifact
     * @return the directory, with a trailing slash
     */
    static String directory(Artifact library) {
        return directory(library.getGroupId(), library.getArtifactId());
    }

    private static String directory(String group, String artifact) {
        return DIRECTORY + group + '.' + artifact + '/';
    }

    /**
     * Places the declarations and, in a library, the notices, and removes notices the library no longer needs.
     *
     * @param shipped everything the module's product ships
     * @param policy  the license policy
     * @param license the product license
     */
    void place(Collection<ShippedComponent> shipped, ReportLicensePolicy policy, ProductLicense license) {
        Map<String, DeclaredFile> packed = PackedFiles.in(this.module, this.output);
        packed.forEach(this::declare);
        List<NoticeComponent> carried = library(this.module) ? carried(shipped, packed) : List.of();
        this.write(
            ThirdPartyNotices.FILE,
            carried.isEmpty() ? "" : new ThirdPartyNotices(policy, carried, license).text()
        );
        this.write(ProductLicense.FILE, carried.isEmpty() ? "" : license.text());
    }

    // A declaration committed beside the file was packed with it already. One an earlier build wrote can be outdated.
    @SneakyThrows
    private void declare(String file, DeclaredFile declared) {
        Path sidecar = this.output.resolve(file + ProvenanceCheck.SIDECAR);
        if (!Files.exists(sidecar) || !Files.readString(sidecar).equals(declared.declaration().text())) {
            Files.writeString(sidecar, declared.declaration().text());
        }
    }

    @SneakyThrows
    private void write(String file, String text) {
        Path directory = this.output.resolve(directory(this.module));
        if (text.isEmpty()) {
            Files.deleteIfExists(directory.resolve(file));
            return;
        }
        Files.createDirectories(directory);
        Files.writeString(directory.resolve(file), text);
    }

    private static boolean library(MavenProject module) {
        return JarPackaging.produced(module.getPackaging()) && !ThirdPartyNoticesMojo.repackages(module);
    }

    // What the module itself brings, a sibling's components naming their carrier, less the files it does not pack.
    private static List<NoticeComponent> carried(
        Collection<ShippedComponent> shipped, Map<String, DeclaredFile> packed
    ) {
        Set<String> names = packed.values().stream().map(DeclaredFile::name).collect(Collectors.toSet());
        return shipped.stream().filter(
            component -> {
                ListedComponent listed = ListedComponent.of(component.location());
                boolean packs = GeneratedNotices.NPM.equals(listed.kind())
                    || names.contains(component.notice().name());
                return listed.carrier().isEmpty() && packs;
            }
        ).map(ShippedComponent::notice).toList();
    }
}

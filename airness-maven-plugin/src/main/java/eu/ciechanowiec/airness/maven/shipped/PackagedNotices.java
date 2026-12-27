package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.artifact.DeclaredContent;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * What a module's build says of the third-party files its archive packs, read back for the check of that archive.
 */
@UtilityClass
public final class PackagedNotices {

    /**
     * Reads the packed files, the files the notices name and the notices a library placed in its output.
     *
     * @param module the module
     * @param output the module's compiled output
     * @return what each archive of the module is held to
     */
    public static DeclaredContent.Declared declared(MavenProject module, Path output) {
        List<ListedComponent.DeclaredBytes> named = new GeneratedNotices(
            Path.of(module.getBuild().getDirectory())
        ).listed().stream().map(ListedComponent::file).toList();
        String directory = LibraryNotices.directory(module);
        Map<String, String> notices = Stream.of(ThirdPartyNotices.FILE, ProductLicense.FILE)
            .map(directory::concat).filter(name -> Files.isRegularFile(output.resolve(name)))
            .collect(Collectors.toUnmodifiableMap(name -> name, name -> text(output.resolve(name))));
        Map<String, String> packed = PackedFiles.in(module, output).entrySet().stream().collect(
            Collectors.toUnmodifiableMap(Map.Entry::getKey, file -> file.getValue().declaration().text())
        );
        return new DeclaredContent.Declared(
            packed, named.stream().map(file -> file.digest().isEmpty() ? file.name() : file.digest())
                .filter(text -> !text.isEmpty()).collect(Collectors.toUnmodifiableSet()),
            DeclaredFiles.ownLicenses(module), notices
        );
    }

    @SneakyThrows
    private static String text(Path file) {
        return Files.readString(file);
    }
}

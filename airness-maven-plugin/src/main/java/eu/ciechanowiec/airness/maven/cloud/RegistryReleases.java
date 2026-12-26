package eu.ciechanowiec.airness.maven.cloud;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.PublisherPage;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.scanner.OpentofuFiles;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * The newer stable releases of the providers the committed lock files pin, read from the registry of OpenTofu.
 *
 * @param address the address of the registry's provider listings
 * @param answers the last answers, which stand in for a registry that cannot be read
 */
public record RegistryReleases(String address, PublisherAnswers answers) {

    private static final String PUBLISHED = "https://registry.opentofu.org/v1/providers/";
    private static final Pattern PROVIDER = Pattern.compile(
        "provider\\s+\"registry\\.opentofu\\.org/(?<name>[\\w-]+/[\\w-]+)\""
            + "\\s*\\{[^}]*?\\bversion\\s*=\\s*\"(?<version>[^\"]+)\""
    );
    private static final Pattern STABLE = Pattern.compile("\\d+(?:\\.\\d+)*");

    /**
     * The listings the registry of OpenTofu publishes.
     *
     * @param answers the last answers, which stand in for a registry that cannot be read
     * @return the listings
     */
    public static RegistryReleases published(PublisherAnswers answers) {
        return new RegistryReleases(PUBLISHED, answers);
    }

    /**
     * Every pinned provider a newer stable release exists of.
     *
     * @param root  the repository root
     * @param files the committed files, of which each lock file is read
     * @return one line per provider and version, with the lock files that pin it
     * @throws IllegalStateException when the registry cannot be read
     */
    public List<String> updates(Path root, Collection<Path> files) {
        Map<Pinned, List<String>> pinned = files.stream()
            .filter(OpentofuFiles::lock)
            .flatMap(file -> providers(root, file))
            .collect(
                Collectors.groupingBy(
                    Map.Entry::getKey, () -> new TreeMap<>(Pinned.ORDER),
                    Collectors.mapping(Map.Entry::getValue, Collectors.toList())
                )
            );
        return pinned.entrySet().stream().flatMap(
            entry -> this.newer(entry.getKey()).map(
                newest -> "%s: %s %s -> %s".formatted(
                    String.join(", ", entry.getValue()), entry.getKey().name(), entry.getKey().version(), newest
                )
            ).stream()
        ).toList();
    }

    private static Stream<Map.Entry<Pinned, String>> providers(Path root, Path file) {
        String place = root.relativize(file).toString().replace('\\', '/');
        return PROVIDER.matcher(Repository.readText(file).orElse("")).results()
            .map(match -> Map.entry(new Pinned(match.group("name"), match.group("version")), place));
    }

    private Optional<String> newer(Pinned provider) {
        String listing = this.address + provider.name() + "/versions";
        String page = this.answers.answer(listing, () -> PublisherPage.listing(listing, RegistryReleases::versions));
        return versions(page).stream()
            .filter(version -> STABLE.matcher(version).matches())
            .map(ComparableVersion::new)
            .max(ComparableVersion::compareTo)
            .filter(newest -> newest.compareTo(new ComparableVersion(provider.version())) > 0)
            .map(ComparableVersion::toString);
    }

    private static List<String> versions(String page) {
        try {
            return new ObjectMapper().readTree(page).path("versions").valueStream()
                .map(release -> release.path("version").asText())
                .toList();
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A provider listing is no JSON: " + exception.getMessage(), exception);
        }
    }

    private record Pinned(String name, String version) {

        private static final Comparator<Pinned> ORDER
            = Comparator.comparing(Pinned::name).thenComparing(Pinned::version);
    }
}

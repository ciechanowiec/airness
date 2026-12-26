package eu.ciechanowiec.airness.maven.cloud;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.container.ImageReference;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import eu.ciechanowiec.airness.governance.version.DataStore;
import eu.ciechanowiec.airness.governance.version.Differences;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Every AWS service an OpenTofu configuration names runs a version AWS supports for another six months, no older than
 * Airness requires, and of the major version the repository runs as a container.
 *
 * <p>A version whose support ends soon fails only once AWS offers a later one that is supported for longer, so the
 * check never asks for a version nobody can take. One whose support is over fails either way. A version the listing
 * doesn't name is noted and not judged by its support, because the listing can lag behind AWS, and ElastiCache offers
 * versions
 * of Valkey, such as 8.2, that Valkey itself never released. The minimum holds for it all the same.
 */
public final class EngineVersionCheck {

    private static final String SUPPORT
        = "AWS services in a version whose standard support has ended or ends within " + EngineSupport.MONTHS
            + " months";
    private static final String MINIMUM = "AWS services in a version older than Airness requires";
    private static final String MAJOR = "RDS instances that name a minor version AWS would keep current (name the major"
        + " version alone, or set auto_minor_version_upgrade to false to hold the minor one)";
    private static final String AGREEMENT
        = "Databases and caches whose major version in AWS differs from the container the repository runs";

    private final List<EngineSupport.Verdict> verdicts;
    private final List<Findings> findings;

    /**
     * Judges every version.
     *
     * @param versions the versions a configuration names
     * @param calendar the support of each engine's releases
     * @param images   every container image the repository names
     * @param today    the day the build runs on
     */
    public EngineVersionCheck(
        ConfiguredEngines versions, SupportCalendar calendar, Collection<NamedImage> images, LocalDate today
    ) {
        List<EngineVersion> named = versions.versions();
        Map<AwsEngine, EngineSupport> support = named.stream().map(EngineVersion::engine).distinct().collect(
            Collectors.toUnmodifiableMap(
                Function.identity(), engine -> new EngineSupport(engine, calendar.releases(engine), today)
            )
        );
        this.verdicts = named.stream()
            .flatMap(version -> Stream.ofNullable(support.get(version.engine())).map(held -> held.judge(version)))
            .toList();
        this.findings = List.of(
            new Findings(SUPPORT, this.verdicts.stream().flatMap(held -> held.offence().stream()).toList()),
            new Findings(MINIMUM, named.stream().flatMap(version -> old(version).stream()).toList()),
            new Findings(MAJOR, named.stream().flatMap(version -> precise(version).stream()).toList()),
            new Findings(AGREEMENT, differing(named, images))
        );
    }

    /**
     * The verdicts over the versions.
     *
     * @return one verdict per rule
     */
    public List<Findings> findings() {
        return List.copyOf(this.findings);
    }

    /**
     * What a reader should know that is no reason to fail: a version the listing doesn't name, and one whose support
     * ends soon while AWS offers no later one.
     *
     * @return one line each
     */
    public List<String> notes() {
        return this.verdicts.stream().flatMap(held -> held.note().stream()).toList();
    }

    private static Optional<String> old(EngineVersion version) {
        return version.engine().product().flatMap(
            product -> product.outdated(version.location(), version.version(), version.version())
        );
    }

    private static Optional<String> precise(EngineVersion version) {
        return version.engine().product().filter(_ -> version.majorAlone())
            .filter(product -> product.minor(version.version()))
            .flatMap(product -> product.major(version.version()))
            .map(major -> "%s: %s; name %s".formatted(version.location(), version.version(), major));
    }

    // One line per product, naming the containers first, when any service runs another major version than any of them.
    private static List<String> differing(Collection<EngineVersion> versions, Collection<NamedImage> images) {
        return Stream.of(DataStore.values()).flatMap(
            product -> {
                List<Place> local = images.stream().distinct()
                    .filter(image -> DataStore.of(image).filter(product::equals).isPresent())
                    .flatMap(image -> Place.of(product, image).stream())
                    .toList();
                List<Place> remote = versions.stream()
                    .filter(version -> version.engine().product().filter(product::equals).isPresent())
                    .map(version -> new Place(version.version(), version.version(), version.location()))
                    .toList();
                boolean agreed = remote.stream().allMatch(
                    place -> local.stream().allMatch(image -> product.agree(image.version(), place.version()))
                );
                return agreed ? Stream.empty() : Stream.of(
                    Differences.of(
                        product.title(), Stream.concat(local.stream(), remote.stream()).toList(), Place::written,
                        Place::location
                    )
                );
            }
        ).toList();
    }

    private record Place(String version, String written, String location) {

        static Optional<Place> of(DataStore product, NamedImage image) {
            String tag = ImageReference.parse(image.reference()).tag().orElse("");
            return product.version(image).map(version -> new Place(version, tag, image.location()));
        }
    }
}

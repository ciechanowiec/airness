package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.dependency.OwnedCoordinate;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.HarnessVersions;
import eu.ciechanowiec.airness.maven.node.project.NpmRegistries;
import eu.ciechanowiec.airness.maven.node.project.ReleaseAgeFloor;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Every npm package a declared node project resolves is admitted by the license allowlist the Maven artifacts
 * answer to, none was published less than the release-age floor ago, no package a node project depends on directly
 * trails its latest stable release by the freshness bound, and every declared node project left the inventory that
 * says so.
 *
 * <p>Bound at {@code package}, beside the Maven license and freshness checks, and fed by
 * {@code node-gate-npm-inventory}, which writes {@code dependencies.json} at {@code prepare-package}. It runs
 * in every module that declares a node project, because each module writes its own inventory. The harness
 * packages are held to the parent's version by {@code wiring}, not to their latest release or to the floor.
 */
@Mojo(name = "npm-dependencies", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class NpmDependenciesMojo extends AbstractGovernanceMojo {

    @Override
    protected boolean applies() {
        return !NpmEvidence.of(this.project()).isEmpty();
    }

    @Override
    protected List<Findings> findings() {
        List<NpmEvidence> evidence = NpmEvidence.of(this.project());
        long elsewhere = NpmLicenses.elsewhere(evidence);
        if (elsewhere > 0) {
            this.getLog().info(
                elsewhere + " resolved npm package(s) are limited to other platforms and not installed here; their"
                    + " licenses are judged where they install"
            );
        }
        Map<String, NpmRegistries> registries = evidence.stream().collect(
            Collectors.toUnmodifiableMap(
                NpmEvidence::subject, entry -> NpmRegistries.of(entry.directory(), System.getenv())
            )
        );
        NpmReleaseAge age = NpmReleaseAge.of(
            released(evidence, _ -> true),
            release -> registry(registries, release).publicationTimes(release.coordinate().artifactId()), Instant.now()
        );
        this.getLog().info("Release-age checking asked npm registries about " + age.scanned() + " release(s)");
        PublisherAnswers answers = PublisherAnswers.inHome();
        NpmFreshness freshness = NpmFreshness.of(
            released(evidence, NpmPackage::direct),
            declared -> registry(registries, declared).versions(declared.coordinate().artifactId(), answers)
        );
        this.getLog().info("Version checking asked npm registries about " + freshness.scanned() + " package(s)");
        answers.standIns().forEach(this.getLog()::warn);
        freshness.updates().forEach(update -> this.getLog().info("  " + update.report()));
        List<Findings> licenses = NpmEvidence.licenses(this.project());
        return Stream.of(licenses, List.of(floor(evidence)), age.findings(), freshness.findings())
            .flatMap(List::stream).toList();
    }

    private static Findings floor(List<NpmEvidence> evidence) {
        return new Findings(
            "pnpm settings that hold the release-age floor at install time",
            evidence.stream().flatMap(
                entry -> ReleaseAgeFloor.problems(entry.directory()).stream()
                    .map(problem -> entry.subject() + ": " + problem)
            ).toList()
        );
    }

    private static NpmRegistries registry(Map<String, NpmRegistries> registries, OwnedCoordinate release) {
        return Optional.ofNullable(registries.get(release.owner())).orElseThrow();
    }

    // The releases of the inventories a registry is asked about, which the harness packages are none of. Nor is a
    // package another one carries, since the release of its carrier decides its version and its age.
    private static List<OwnedCoordinate> released(List<NpmEvidence> evidence, Predicate<NpmPackage> asked) {
        return evidence.stream().flatMap(
            entry -> readable(entry).stream().filter(found -> found.edges().carried().isEmpty()).filter(asked)
                .filter(found -> !HarnessVersions.harnessPackage(found.name()))
                .map(found -> NpmFreshness.npm(entry.subject(), found.name(), found.version()))
        ).toList();
    }

    // An unreadable inventory is already the license verdict's finding, and no registry can be asked about it.
    private static List<NpmPackage> readable(NpmEvidence entry) {
        try {
            return entry.packages();
        } catch (IllegalStateException _) {
            return List.of();
        }
    }
}

package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.report.evidence.PackageUrl;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * What a module's notices name and its dependency graph doesn't: the third-party files it declares, such as fonts, and
 * the loader the Spring Boot plugin adds to an archive. The report lists them too, so it counts what the notices count.
 */
@UtilityClass
public final class NoticedPackages {

    private static final String PACKAGE_URL = "pkg:";
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Reads the components of a module's notices that the report would leave out. An npm package is none of them,
     * because the inventory of its node project names it.
     *
     * @param module the module's id
     * @param build  the module's build directory
     * @param known  the packages the report lists already
     * @return the others, as packages the product ships
     */
    public static List<ReportPackage> read(String module, Path build, Collection<ReportPackage> known) {
        Set<String> coordinates = known.stream().filter(ReportPackage::production).map(ReportPackage::coordinate)
            .collect(Collectors.toUnmodifiableSet());
        List<JsonNode> addressed = coordinates.stream().filter(coordinate -> coordinate.startsWith(PACKAGE_URL))
            .map(PackageUrl::parse).map(address -> address.component(List.of(), List.of()))
            .<JsonNode>map(JSON::valueToTree).toList();
        return new GeneratedNotices(build).entries().stream()
            .filter(entry -> !GeneratedNotices.NPM.equals(entry.path(GeneratedNotices.KIND).asText()))
            .filter(entry -> !coordinates.contains(entry.path(GeneratedNotices.NAME).asText()))
            .filter(entry -> addressed.stream().noneMatch(ListedComponent.of(entry)::named))
            .map(entry -> shipped(module, entry)).toList();
    }

    private static ReportPackage shipped(String module, JsonNode entry) {
        boolean maven = GeneratedNotices.MAVEN.equals(entry.path(GeneratedNotices.KIND).asText());
        String archive = entry.path(GeneratedNotices.ARCHIVE).asText();
        return new ReportPackage(
            maven ? entry.path(GeneratedNotices.NAME).asText() : ListedComponent.of(entry).reference(),
            LicenseExpression.alternatives(entry.path(GeneratedNotices.DECLARED).asText()),
            List.of(new ReportUse(module, ReportUse.PRODUCTION, ReportUse.BUNDLED)),
            archive.isEmpty() ? Map.of() : ReportNotices.read(Path.of(archive))
        );
    }
}

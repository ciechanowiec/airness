package eu.ciechanowiec.airness.maven.npm;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.RuntimeQueries;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One project's explanation of one package's advisory, never a package-wide waiver.
 *
 * @param packageName the exact npm package name, {@code toolchain/node} or {@code toolchain/pnpm} for the toolchain's
 *                    runtimes, or {@code node} or {@code openjdk} for one an image of the project holds
 * @param identity    a literal canonical advisory identifier or alias
 * @param mitigation  the explanation, removal plan and date retained in the report
 */
record NpmMitigation(String packageName, String identity, ReportMitigation mitigation) {

    private static final String PNPM = "toolchain/pnpm";
    private static final Pattern PACKAGE = Pattern.compile(
        "toolchain/(?:node|pnpm)|(?:@[a-z0-9._-]+/)?[a-z0-9][a-z0-9._-]*"
    );
    private static final Pattern IDENTITY = Pattern.compile("[A-Z][A-Za-z0-9-]+");
    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    static NpmMitigation of(JsonNode declaration) {
        String name = ReportJson.required(declaration, "package");
        String identity = ReportJson.required(declaration, "advisory");
        if (!PACKAGE.matcher(name).matches() || !IDENTITY.matcher(identity).matches()) {
            throw new IllegalStateException("An npm mitigation must name an exact package and a literal advisory");
        }
        String date = date(ReportJson.required(declaration, "addedOn"));
        return new NpmMitigation(
            name, identity, new ReportMitigation(
                ReportJson.required(declaration, "reason"), ReportJson.required(declaration, "mitigation"), date, false
            )
        );
    }

    private static String date(String date) {
        try {
            LocalDate.parse(date);
        } catch (DateTimeParseException exception) {
            throw new IllegalStateException(
                "An npm mitigation addedOn must be a calendar date in YYYY-MM-DD form", exception
            );
        }
        if (!DATE.matcher(date).matches()) {
            throw new IllegalStateException("An npm mitigation addedOn must use YYYY-MM-DD form");
        }
        return date;
    }

    boolean matches(OsvAdvisory finding) {
        String name = this.packageName.startsWith("@") ? "%40" + this.packageName.substring(1) : this.packageName;
        String artifact = finding.advisory().artifact();
        boolean pnpm = PNPM.equals(this.packageName) && artifact.startsWith(RuntimeQueries.PNPM);
        boolean named = pnpm || Stream.of("pkg:npm/" + name, "pkg:generic/" + this.packageName)
            .anyMatch(purl -> artifact.startsWith(purl + '@'));
        return named && finding.identifiers().contains(this.identity);
    }

    ReportAdvisory apply(ReportAdvisory advisory) {
        return new ReportAdvisory(
            advisory.identity(), advisory.severity(), advisory.artifact(), advisory.modules(), advisory.description(),
            Optional.of(this.mitigation), advisory.aliases()
        );
    }

    String description() {
        return this.packageName + ' ' + this.identity;
    }
}

package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.report.evidence.MavenReportPolicy;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;

/**
 * Writes the third-party notices of a module, the product license and the components file beside them, from everything
 * the module's product ships as far as the build knows it.
 *
 * @param metadata the reader of supplier POMs
 * @param sources  the resolver of what a component published beside its archive
 * @param reactor  the modules the build holds
 * @param log      where an incomplete component is reported
 */
record NoticesGeneration(
    MavenLicenseMetadata metadata, ComponentSources sources, List<MavenProject> reactor, Log log
) {

    private static final String POM = "pom";

    NoticesGeneration {
        reactor = List.copyOf(reactor);
    }

    /**
     * Generates the files of one module.
     *
     * @param module   the module, with its runtime dependencies resolved
     * @param output   the module's compiled output
     * @param skipping whether the build skips the gates that write the npm evidence
     * @return what was written
     */
    Generated generate(MavenProject module, Path output, boolean skipping) {
        ReportLicensePolicy policy = MavenReportPolicy.from(module);
        List<ShippedComponent> shipped = new ShippedInventory(
            this.metadata, policy, this.sources, this.reactor, skipping, this.log
        ).of(module);
        ProductLicense license = ThirdPartyNoticesMojo.product(module);
        ThirdPartyNotices notices = new ThirdPartyNotices(
            policy, shipped.stream().map(ShippedComponent::notice).toList(), license
        );
        List<ObjectNode> entries = shipped.stream().map(
            component -> component.location().put(GeneratedNotices.NAME, component.notice().name())
                .put("license", notices.license(component.notice()))
                .put(GeneratedNotices.LGPL, notices.lgplOnly(component.notice()))
        ).toList();
        String text = shipped.isEmpty() ? "" : notices.text();
        List<Path> outputs = POM.equals(module.getPackaging()) ? List.of() : List.of(output);
        new GeneratedNotices(Path.of(module.getBuild().getDirectory())).write(text, license.text(), entries, outputs);
        this.log.info("Third-party notices name " + notices.components().size() + " component(s)");
        return new Generated(text, license, policy, shipped);
    }

    /**
     * What one generation wrote.
     *
     * @param text    the notices, empty for a module that ships no third-party component
     * @param license the product license
     * @param policy  the license policy the components were named by
     * @param shipped the components
     */
    record Generated(
        String text, ProductLicense license, ReportLicensePolicy policy, List<ShippedComponent> shipped
    ) {

        Generated {
            shipped = List.copyOf(shipped);
        }
    }
}

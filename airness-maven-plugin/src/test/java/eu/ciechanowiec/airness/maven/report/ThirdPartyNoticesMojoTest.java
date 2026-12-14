package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.io.File;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Build;
import org.apache.maven.model.Developer;
import org.apache.maven.model.License;
import org.apache.maven.model.Model;
import org.apache.maven.model.Organization;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

/**
 * The notices enter the compiled output only of a module whose archive embeds its dependencies, so a library's
 * archive never carries a claim about components it does not hold.
 */
class ThirdPartyNoticesMojoTest {

    private static final String MAVEN = "org.apache.maven.plugins";
    private static final String JAR = "jar";
    private static final String BOOT = "org.springframework.boot";
    private static final String BOOT_PLUGIN = "spring-boot-maven-plugin";
    private static final String OWN_GROUP = "org.sample";
    private static final Artifact COPIED = dependency("org.copied", "copied");
    private static final Artifact EXCLUDED = dependency("io.micrometer", "micrometer-core");
    private static final Artifact CARRIED = dependency("org.languagetool", "languagetool-core");
    private static final Artifact OWN = dependency(OWN_GROUP, "sibling");

    @Test
    void placesTheNoticesInAWebArchiveAndAModuleThatShadesAssemblesOrRepackages() {
        assertTrue(ThirdPartyNoticesMojo.repackages(module("war", "", "", "")));
        assertTrue(ThirdPartyNoticesMojo.repackages(module(JAR, MAVEN, "maven-shade-plugin", "shade")));
        assertTrue(ThirdPartyNoticesMojo.repackages(module(JAR, MAVEN, "maven-assembly-plugin", "single")));
        assertTrue(
            ThirdPartyNoticesMojo.repackages(
                module(JAR, BOOT, BOOT_PLUGIN, "repackage")
            )
        );
    }

    @Test
    void placesTheNoticesWhereTheRepackagingGoalIsNamedOnTheCommandLine() {
        assertTrue(ThirdPartyNoticesMojo.repackages(module(JAR, BOOT, BOOT_PLUGIN, "")));
    }

    @Test
    void leavesALibraryAlone() {
        assertFalse(ThirdPartyNoticesMojo.repackages(module(JAR, "", "", "")));
        assertFalse(ThirdPartyNoticesMojo.repackages(module(JAR, MAVEN, "maven-jar-plugin", JAR)));
    }

    @Test
    void writesTheProductLicenseFromTheModelWithTheCanonicalText() {
        Model model = new Model();
        model.setArtifactId("consumer");
        model.setName("Consumer");
        model.setVersion("9.4.2");
        model.setInceptionYear("2026");
        License license = new License();
        license.setName("MIT-0");
        model.addLicense(license);
        Organization organization = new Organization();
        organization.setName("Sample Organization");
        model.setOrganization(organization);
        ProductLicense product = ThirdPartyNoticesMojo.product(new MavenProject(model));
        String text = product.text();
        assertAll(
            () -> assertEquals("Consumer 9.4.2", product.product()),
            () -> assertTrue(
                text.contains("\nConsumer is licensed under MIT-0.\nCopyright 2026 Sample Organization.\n"), text
            ),
            () -> assertTrue(
                text.contains(
                    "\nMIT-0\n" + "-".repeat(80) + "\n\nMIT No Attribution\n\nCopyright 2026 Sample Organization\n"
                ),
                "the canonical template is filled with the model's year and organization"
            )
        );
    }

    @Test
    void namesTheDevelopersOfAProductWhoseModelNamesNoOrganizationAndItsArtifactWhenItIsUnnamed() {
        Model model = new Model();
        model.setArtifactId("consumer");
        model.setVersion("1.0");
        License license = new License();
        license.setName("LicenseRef-Proprietary");
        model.addLicense(license);
        Developer developer = new Developer();
        developer.setName("Sample Developer");
        model.addDeveloper(developer);
        ProductLicense product = ThirdPartyNoticesMojo.product(new MavenProject(model));
        assertAll(
            () -> assertEquals("consumer 1.0", product.product()),
            () -> assertTrue(
                product.text().contains(
                    "\nconsumer is licensed under LicenseRef-Proprietary.\nCopyright Sample Developer.\n"
                )
            )
        );
    }

    /*
     * A dependency the artifact set leaves out ships nothing, unless the shade carries its archive whole, as a
     * library under the LGPL ships. A dependency of the project's own group is the project's own code.
     */
    @Test
    void namesTheDependenciesTheShadeCopiesOrCarriesWholeAndNoneItLeavesOut() {
        MavenProject module = module(JAR, MAVEN, "maven-shade-plugin", "shade");
        module.getBuild().getPlugins().getFirst().getExecutions().getFirst().setConfiguration(shading());
        module.setGroupId(OWN_GROUP);
        module.setArtifacts(new LinkedHashSet<>(List.of(COPIED, EXCLUDED, CARRIED, OWN)));
        assertEquals(List.of(COPIED, CARRIED), ThirdPartyNoticesMojo.thirdParty(module));
        MavenProject library = module(JAR, "", "", "");
        library.setGroupId(OWN_GROUP);
        library.setArtifacts(new LinkedHashSet<>(List.of(COPIED, EXCLUDED, OWN)));
        assertEquals(List.of(EXCLUDED, COPIED), ThirdPartyNoticesMojo.thirdParty(library), "a library ships all");
    }

    // Leaves out micrometer and LanguageTool's core, and carries the latter whole.
    private static Xpp3Dom shading() {
        Xpp3Dom excludes = new Xpp3Dom("excludes");
        excludes.addChild(value("exclude", "io.micrometer:*"));
        excludes.addChild(value("exclude", "org.languagetool:languagetool-core"));
        Xpp3Dom set = new Xpp3Dom("artifactSet");
        set.addChild(excludes);
        Xpp3Dom include = new Xpp3Dom("transformer");
        include.setAttribute("implementation", "org.apache.maven.plugins.shade.resource.IncludeResourceTransformer");
        include.addChild(value("resource", "lib/languagetool-core.jar"));
        include.addChild(value("file", "/build/target/lib/languagetool-core.jar"));
        Xpp3Dom transformers = new Xpp3Dom("transformers");
        transformers.addChild(include);
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        configuration.addChild(set);
        configuration.addChild(transformers);
        return configuration;
    }

    @Test
    void readsTheSourceOnlyOfAComponentUnderALicenseWhoseConditionIsItsCopyrightNotice() {
        ReportLicensePolicy policy = new ReportLicensePolicy(
            Set.of("MIT", "BSD-3-Clause", "Apache-2.0", "ISC"), Map.of("The MIT License", "MIT")
        );
        assertTrue(ThirdPartyNoticesMojo.copyrighted(policy, List.of("The MIT License")));
        assertTrue(ThirdPartyNoticesMojo.copyrighted(policy, List.of("BSD-3-Clause")));
        assertTrue(ThirdPartyNoticesMojo.copyrighted(policy, List.of("ISC")));
        assertFalse(ThirdPartyNoticesMojo.copyrighted(policy, List.of("Apache-2.0")));
        assertFalse(ThirdPartyNoticesMojo.copyrighted(policy, List.of("Apache-2.0", "MIT")), "Apache is chosen");
        assertFalse(ThirdPartyNoticesMojo.copyrighted(policy, List.of("SSPL-1.0")), "a refused one has no choice");
    }

    private static Artifact dependency(String group, String name) {
        Artifact artifact = new DefaultArtifact(
            group, name, "1.0", "runtime", JAR, "", new DefaultArtifactHandler(JAR)
        );
        artifact.setFile(new File("repository", name + "-1.0.jar"));
        return artifact;
    }

    private static Xpp3Dom value(String name, String text) {
        Xpp3Dom element = new Xpp3Dom(name);
        element.setValue(text);
        return element;
    }

    private static MavenProject module(String packaging, String group, String artifact, String goal) {
        Model model = new Model();
        model.setPackaging(packaging);
        Build build = new Build();
        if (!group.isEmpty()) {
            build.addPlugin(plugin(group, artifact, goal));
        }
        model.setBuild(build);
        return new MavenProject(model);
    }

    // A plugin with no goal is one the module declares and whose goal is named on the command line.
    private static Plugin plugin(String group, String artifact, String goal) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(group);
        plugin.setArtifactId(artifact);
        if (!goal.isEmpty()) {
            PluginExecution execution = new PluginExecution();
            execution.addGoal(goal);
            plugin.addExecution(execution);
        }
        return plugin;
    }
}

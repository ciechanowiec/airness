package eu.ciechanowiec.airness.it.maven;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * The consumer the model cases edit, the company parent beside it, and the project files each case starts from. Every
 * case writes the project files it builds from before it builds, so the cases share the two projects in any order.
 */
@UtilityClass
final class ModelPolicyFixtures {

    /**
     * The project file of either project.
     */
    static final String POM = "pom.xml";

    /**
     * The goal every model case runs, which judges the project model.
     */
    static final String SETTINGS = "airness:project-settings";

    /**
     * The command-line test skip, which a case adds when it needs no dependency resolved.
     */
    static final String SKIP_TESTS = "-DskipTests";

    private static final String PROJECT_END = "</project>";
    private static final String COMPANY_ARTIFACT = "<artifactId>company-parent</artifactId>";

    private static final String COMPANY_PARENT = """
        <parent><groupId>org.sample</groupId>
                <artifactId>company-parent</artifactId><version>9.4.2</version>
                <relativePath>../company-parent/pom.xml</relativePath></parent>""";

    private static final String DEPENDENCY_START = """
        <dependencies><dependency><groupId>org.apache.commons</groupId>
                    <artifactId>commons-text</artifactId><version>""";

    private static final String DEPENDENCY_END = """
        </version></dependency></dependencies>
        </project>""";

    /**
     * The consumer every model case edits.
     *
     * @return the consumer
     */
    static Consumer consumer() {
        return Projects.CONSUMER;
    }

    /**
     * The consumer's project file as it was copied, which a case of the consumer alone starts from.
     *
     * @return the text
     */
    static String original() {
        return Projects.ORIGINAL;
    }

    /**
     * The company parent, a directory beside the consumer that a case writes the project file of.
     *
     * @return the project
     */
    static Consumer companyParent() {
        return Projects.COMPANY;
    }

    /**
     * The company parent's project file before a case changes it: the consumer's, renamed and packaged as a pom.
     *
     * @return the text
     */
    static String parentOriginal() {
        return Projects.PARENT_ORIGINAL;
    }

    /**
     * The consumer's project file that inherits the company parent by its relative path, outside the reactor.
     *
     * @return the text
     */
    static String childOriginal() {
        return Projects.CHILD_ORIGINAL;
    }

    /**
     * Adds a dependency on commons-text to a project file, versioned by a literal.
     *
     * @param pom     the project file's text
     * @param literal the version
     * @return the edited text
     */
    static String literallyVersioned(String pom, String literal) {
        if (!pom.contains(PROJECT_END)) {
            throw new IllegalArgumentException("no project end");
        }
        return ConsumerSteps.replaceFirst(pom, PROJECT_END, DEPENDENCY_START + literal + DEPENDENCY_END);
    }

    /**
     * Adds a dependency on commons-text to a project file, versioned by a reference to a property.
     *
     * @param pom      the project file's text
     * @param property the property's name
     * @return the edited text
     */
    static String propertyVersioned(String pom, String property) {
        return literallyVersioned(pom, "${" + property + "}");
    }

    /**
     * Declares a property first in a project file's properties, as a parent the consumer inherits declares it.
     *
     * @param pom   the project file's text
     * @param name  the property's name
     * @param value its value
     * @return the edited text
     */
    static String withFirstProperty(String pom, String name, String value) {
        String declared = "<" + name + ">" + value + "</" + name + ">";
        return ConsumerSteps.replaceFirst(pom, "<properties>", "<properties>" + declared);
    }

    /**
     * Writes the project files of the company parent and of the consumer, its child, before a build.
     *
     * @param parent the company parent's project file
     * @param child  the consumer's project file
     * @return the consumer
     */
    static Consumer withProjects(String parent, String child) {
        Projects.COMPANY.write(POM, parent);
        return Projects.CONSUMER.write(POM, child);
    }

    /**
     * Writes a company parent that declares a property the harness owns, and the consumer that inherits it by its
     * relative path.
     *
     * @param property the property's name
     * @param value    its value
     * @return the consumer
     */
    static Consumer inheriting(String property, String value) {
        return withProjects(withFirstProperty(Projects.PARENT_ORIGINAL, property, value), Projects.CHILD_ORIGINAL);
    }

    /**
     * Installs the company parent's project file into the local repository a consumer build reads, as a parent
     * published elsewhere is, running Maven in this clone as the shell suite did.
     *
     * @param id the name the execution's log is written under, unique within the run
     * @throws IOException when the installation fails
     */
    static void installCompanyParent(String id) throws IOException {
        String pom = Projects.COMPANY.directory().resolve(POM).toString();
        Execution installed = Execution.run(
            id, Harness.repository(), Map.of("MAVEN_ARGS", Harness.mavenArguments()), List.of(
                "mvn", "--batch-mode", "--no-transfer-progress", "--non-recursive", "install:install-file",
                "-Dfile=" + pom, "-DpomFile=" + pom
            )
        );
        if (installed.status() != 0) {
            throw new IOException(
                "setup " + id + " failed in " + Harness.repository() + System.lineSeparator() + installed
            );
        }
    }

    private static final class Projects {

        private static final Consumer CONSUMER = Consumer.copy("model-policy");
        private static final String ORIGINAL = CONSUMER.read(POM).orElseThrow();
        private static final Consumer COMPANY = Consumer.empty("company-parent");
        private static final String PARENT_ORIGINAL = ConsumerSteps.replaceFirst(
            ConsumerSteps.replaceFirst(ORIGINAL, "<artifactId>consumer</artifactId>", COMPANY_ARTIFACT),
            "<version>9.4.2</version>", "<version>9.4.2</version><packaging>pom</packaging>"
        );
        private static final String CHILD_ORIGINAL = ORIGINAL.replaceFirst("(?s)<parent>.*?</parent>", COMPANY_PARENT);
    }
}

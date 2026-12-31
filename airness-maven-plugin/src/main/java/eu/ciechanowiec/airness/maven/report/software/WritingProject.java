package eu.ciechanowiec.airness.maven.report.software;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.GitPlumbing;
import eu.ciechanowiec.airness.governance.software.SoftwareReport;
import eu.ciechanowiec.airness.governance.software.SoftwareReportDocument;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.BuildPluginManager;
import org.apache.maven.plugin.MojoFailureException;

/**
 * Has adocent check the software report and convert it to PDF.
 *
 * <p>The document and the files adocent needs beside it stand in a temporary directory outside the repository, because
 * adocent works on no document that Git ignores, which everything beneath a build directory is.
 *
 * <p>The directory is a Git repository before adocent sees it. In any other directory adocent makes one with a first
 * commit, which needs the Git identity of a person, and a CI machine has none. That commit would also run the hooks
 * and the signing of whoever builds the project.
 *
 * @param goals the goals of adocent
 */
public record WritingProject(AdocentGoals goals) {

    private static final String TITLE = "Software report as adocent checks it";

    /**
     * Prepares the run of adocent.
     *
     * @param plugins the plugin manager of the running Maven
     * @param session the session of the build
     * @return the writing project
     */
    public static WritingProject of(BuildPluginManager plugins, MavenSession session) {
        return new WritingProject(AdocentGoals.of(plugins, session));
    }

    /**
     * The plugin that converts the report, in the release this version of Airness runs whatever a project names.
     *
     * @return the plugin
     */
    public static Plugin adocent() {
        return AdocentGoals.plugin(AdocentGoals.shipped());
    }

    /**
     * Writes, checks and converts a report.
     *
     * @param report what it states
     * @return the PDF, and what adocent found in the text
     */
    public Printed printed(SoftwareReport report) {
        try {
            return this.within(Files.createTempDirectory("airness-software-report-"), report);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write the software report", exception);
        }
    }

    private Printed within(Path directory, SoftwareReport report) throws IOException {
        try {
            return this.converted(report, directory);
        } finally {
            removed(directory);
        }
    }

    private Printed converted(SoftwareReport report, Path directory) throws IOException {
        for (
            Map.Entry<String, String> file : SoftwareReportDocument.files(report, this.goals.release()).entrySet()
        ) {
            Path target = directory.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue());
        }
        GitPlumbing.run(directory, List.of("init", "--quiet"));
        this.completed("init", directory, Map.of("directory", directory.toString()));
        List<String> findings = this.linted(directory);
        Path output = directory.resolve("printed");
        this.completed("convert", directory, Map.of("formats", "pdf", "outputDirectory", output.toString()));
        return new Printed(
            Files.readAllBytes(output.resolve(SoftwareReportDocument.DOCUMENT.replace(".adoc", ".pdf"))),
            new Findings(TITLE, findings)
        );
    }

    // The log already holds every finding with its line, as in the lint of the project's own documents.
    private List<String> linted(Path directory) {
        try {
            this.goals.run("lint", directory, Map.of("skipTests", "false"));
            return List.of();
        } catch (MojoFailureException _) {
            return List.of(
                "adocent found the errors above in the text of the report. Reword the ones that name a value of the"
                    + " project, such as its name, and report the others to Airness"
            );
        }
    }

    private void completed(String goal, Path directory, Map<String, String> settings) {
        try {
            this.goals.run(goal, directory, settings);
        } catch (MojoFailureException exception) {
            throw new IllegalStateException("adocent refused the software report in its goal " + goal, exception);
        }
    }

    private static void removed(Path directory) throws IOException {
        try (Stream<Path> tree = Files.walk(directory)) {
            for (Path path : tree.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /**
     * A printed report.
     */
    public static final class Printed {

        private final byte[] pdf;
        private final Findings findings;

        Printed(byte[] pdf, Findings findings) {
            this.pdf = pdf.clone();
            this.findings = findings;
        }

        /**
         * The report itself.
         *
         * @return the PDF
         */
        public byte[] pdf() {
            return this.pdf.clone();
        }

        /**
         * What adocent found in the text.
         *
         * @return the findings, empty for a text without errors
         */
        public Findings findings() {
            return this.findings;
        }
    }
}

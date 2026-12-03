package eu.ciechanowiec.airness.maven;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.BuildPracticesCheck;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.MetadataBounds;
import eu.ciechanowiec.airness.governance.PomLayoutCheck;
import eu.ciechanowiec.airness.governance.PomPortabilityCheck;
import eu.ciechanowiec.airness.governance.ProjectMetadata;
import eu.ciechanowiec.airness.governance.RootMetadataCheck;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Year;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import net.revelc.code.formatter.java.JavaFormatter;
import net.revelc.code.impsort.ImpSort;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StarterCopyTest {

    private static final String VERSION = "9.8.7";
    private static final Year YEAR = Year.of(2026);
    private static final String SNAPSHOT_VERSION = "9.8.8-SNAPSHOT";
    // Names the starter, which the copy renames everywhere else, so the goal shows it is written as given.
    private static final String GOAL = "Task Tracker lets a starter team keep its tasks and their due days.";
    private static final String REGIONED = """
        <plugins>
            <!-- @SNAPSHOT_ONLY_BEGIN@ -->
            <plugin>registry</plugin>
            <!-- @SNAPSHOT_ONLY_END@ -->
            <plugin>build</plugin>
        </plugins>
        """;
    private static final String IMAGE = "src/main/resources/static/images/empty.webp";
    // The print width of the Prettier configuration the node gates check the pages of an application against.
    private static final int PRINT_WIDTH = 120;
    private static final StarterRequest REQUEST = StarterRequest.of(
        "org.sample", "task-tracker", Optional.of("org.sample.tracker"), Optional.of("Task Tracker")
    ).aimed(GOAL).owned(
        new StarterOwner(
            "Müller & Söhne", "https://git.sample.org/task-tracker", "LicenseRef-Proprietary", YEAR
        )
    );

    @TempDir
    private Path directory;

    @Test
    void movesTheCodeToThePackageAndDropsTheFixtureSuffix() {
        assertEquals(
            "src/main/java/org/sample/tracker/web/Htmx.java",
            StarterCopy.target("src/main/java/com/example/starter/web/Htmx.java", REQUEST)
        );
        assertEquals("pom.xml", StarterCopy.target("pom.xml.fixture", REQUEST));
        assertEquals(
            "tests/e2e/task-tracker.e2e.spec.ts", StarterCopy.target("tests/e2e/starter.e2e.spec.ts", REQUEST)
        );
    }

    @Test
    void renamesTheApplicationButNotASpringBootStarter() {
        String text = """
            package com.example.starter.web;
            name: starter
            COPY target/starter-*.jar application.jar
            <title>Starter</title>
            spring-boot-starter-web
            starters and Starters
            """;

        assertEquals(
            """
                package org.sample.tracker.web;
                name: task-tracker
                COPY target/task-tracker-*.jar application.jar
                <title>Task Tracker</title>
                spring-boot-starter-web
                starters and Starters
                """,
            StarterCopy.content("src/Main.java", text, REQUEST, VERSION)
        );
    }

    @Test
    void copiesAFileThatIsNotTextByteForByte() {
        // A PNG signature, a byte UTF-8 never uses, and the word starter, which a text would have renamed.
        byte[] image = HexFormat.of().parseHex("89504e47ff73746172746572");

        assertArrayEquals(image, StarterCopy.copied("images/logo.png", image, REQUEST, VERSION));
    }

    @Test
    void renamesTheApplicationInAFileThatIsText() {
        byte[] text = "name: starter\n".getBytes(StandardCharsets.UTF_8);

        assertEquals(
            "name: task-tracker\n",
            new String(StarterCopy.copied("application.yaml", text, REQUEST, VERSION), StandardCharsets.UTF_8)
        );
    }

    @Test
    void fillsThePlaceholdersOfThePomAndLeavesItsProseAlone() {
        String pom = """
            <version>@AIRNESS_VERSION@</version>
            <groupId>@GROUP_ID@</groupId>
            <artifactId>@ARTIFACT_ID@</artifactId>
            <name>@NAME@</name>
            <url>@URL@</url>
            <inceptionYear>@INCEPTION_YEAR@</inceptionYear>
            <organization><name>@ORGANIZATION@</name></organization>
            <license><name>@LICENSE@</name></license>
            <connection>@SCM_CONNECTION@</connection>
            <airness.package.root>@PACKAGE@</airness.package.root>
            <!-- arrives through a starter -->
            """;

        assertEquals(
            """
                <version>9.8.7</version>
                <groupId>org.sample</groupId>
                <artifactId>task-tracker</artifactId>
                <name>Task Tracker</name>
                <url>https://git.sample.org/task-tracker</url>
                <inceptionYear>2026</inceptionYear>
                <organization><name>Müller &amp; Söhne</name></organization>
                <license><name>LicenseRef-Proprietary</name></license>
                <connection>scm:git:https://git.sample.org/task-tracker.git</connection>
                <airness.package.root>org.sample.tracker</airness.package.root>
                <!-- arrives through a starter -->
                """,
            StarterCopy.content("pom.xml.fixture", pom, REQUEST, VERSION)
        );
    }

    @Test
    void dropsASnapshotRegionForAReleasedHarness() {
        assertEquals(
            """
                <plugins>
                    <plugin>build</plugin>
                </plugins>
                """,
            StarterCopy.content("pom.xml.fixture", REGIONED, REQUEST, VERSION)
        );
    }

    @Test
    void keepsASnapshotRegionWithoutItsMarkersForASnapshotHarness() {
        assertEquals(
            """
                <plugins>
                    <plugin>registry</plugin>
                    <plugin>build</plugin>
                </plugins>
                """,
            StarterCopy.content("pom.xml.fixture", REGIONED, REQUEST, SNAPSHOT_VERSION)
        );
    }

    @Test
    @SneakyThrows
    void installsAReleasedHarnessFromThePublicRegistry() {
        try (StarterTemplate starter = StarterTemplate.open(StarterCopyTest.class.getClassLoader(), "spring-boot")) {
            StarterCopy.write(starter.root(), this.directory, REQUEST, VERSION);
        }

        assertFalse(Files.readString(this.directory.resolve("pom.xml")).contains("npm-registry.py"));
        assertFalse(Files.readString(this.directory.resolve(".gitignore")).contains(".npmrc"));
        assertFalse(Files.readString(this.directory.resolve("AGENTS.md")).contains("local npm registry"));
    }

    @Test
    @SneakyThrows
    void servesASnapshotHarnessFromTheLocalRegistry() {
        try (StarterTemplate starter = StarterTemplate.open(StarterCopyTest.class.getClassLoader(), "spring-boot")) {
            StarterCopy.write(starter.root(), this.directory, REQUEST, SNAPSHOT_VERSION);
        }

        assertTrue(Files.readString(this.directory.resolve("pom.xml")).contains("npm-registry.py"));
        assertTrue(Files.readString(this.directory.resolve(".gitignore")).contains(".npmrc"));
        assertTrue(Files.readString(this.directory.resolve("AGENTS.md")).contains("local npm registry"));
        try (Stream<Path> files = Files.walk(this.directory)) {
            assertEquals(
                0L, files.filter(Files::isRegularFile).filter(StarterCopyTest::mentionsTheStarter).count(),
                "no file keeps a region marker"
            );
        }
    }

    @Test
    @SneakyThrows
    void writesEveryFileOfTheStarterUnderTheApplicationsNames() {
        try (StarterTemplate starter = StarterTemplate.open(StarterCopyTest.class.getClassLoader(), "spring-boot")) {
            StarterCopy.write(starter.root(), this.directory, REQUEST, VERSION);
            assertArrayEquals(
                Files.readAllBytes(starter.root().resolve(IMAGE)), Files.readAllBytes(this.directory.resolve(IMAGE)),
                "an image is copied byte for byte"
            );
        }

        assertTrue(
            Files.readString(this.directory.resolve("pom.xml")).contains("<artifactId>task-tracker</artifactId>")
        );
        assertTrue(Files.readString(this.directory.resolve("package.json")).contains("\"@airness/node\": \"9.8.7\""));
        assertTrue(
            Files.readString(this.directory.resolve("package.json")).contains("\"license\": \"LicenseRef-Proprietary\"")
        );
        assertTrue(Files.isRegularFile(this.directory.resolve("src/main/java/org/sample/tracker/Application.java")));
        assertTrue(
            Files.readString(this.directory.resolve("AGENTS.md")).startsWith("## Task Tracker\n\n" + GOAL + "\n"),
            "the goal opens the instructions as given, the starter's names in it unchanged"
        );
        assertTrue(Files.isRegularFile(this.directory.resolve(".gitignore")));
        assertTrue(Files.readString(this.directory.resolve("compose.yaml")).contains("services:"));
        assertFalse(Files.exists(this.directory.resolve("src/main/java/com")));
        try (Stream<Path> files = Files.walk(this.directory)) {
            assertEquals(
                0L, files.filter(Files::isRegularFile).filter(StarterCopyTest::mentionsTheStarter).count(),
                "no file keeps the starter's package or a placeholder"
            );
        }
    }

    @Test
    @SneakyThrows
    void writesTheFilesEveryStarterSharesUnchangedUnderTheirOwnNames() {
        try (
            StarterTemplate shared = StarterTemplate.shared(StarterCopyTest.class.getClassLoader());
            Stream<Path> walk = Files.walk(shared.root())
        ) {
            List<Path> stored = walk.filter(Files::isRegularFile).toList();
            StarterCopy.write(shared.root(), this.directory, REQUEST, VERSION);

            assertEquals(
                List.of(), stored.stream().filter(file -> !file.toString().endsWith(StarterCopy.FIXTURE)).toList(),
                "a shared file takes effect only in the application, so each is stored under the fixture suffix"
            );
            for (Path file : stored) {
                String relative = shared.root().relativize(file).toString();
                String written = relative.substring(0, relative.length() - StarterCopy.FIXTURE.length());
                assertArrayEquals(
                    Files.readAllBytes(file), Files.readAllBytes(this.directory.resolve(written)),
                    written + " names nothing the application renames, so it is written as it is stored"
                );
            }
        }

        assertTrue(Files.isRegularFile(this.directory.resolve(".agents/skills/guideline-review/SKILL.md")));
        assertTrue(Files.isRegularFile(this.directory.resolve(".claude/skills/guideline-review/SKILL.md")));
    }

    @Test
    @SneakyThrows
    void anApplicationNormalizedAfterTheCopyMeetsTheFormattingItIsJudgedBy() {
        try (StarterTemplate starter = StarterTemplate.open(StarterCopyTest.class.getClassLoader(), "spring-boot")) {
            StarterCopy.write(starter.root(), this.directory, REQUEST, VERSION);
        }
        List<Path> roots = List.of(this.directory.resolve("src/main/java"), this.directory.resolve("src/test/java"));
        String target = this.directory.resolve("target").toString();

        SourceFormattingMojo.normalize(roots, new SystemStreamLog(), target);

        JavaFormatter formatter = SourceFormattingMojo.formatter(new SystemStreamLog(), target);
        ImpSort sorter = SourceFormattingMojo.sorter();
        Predicate<Path> judged = source -> SourceFormattingMojo.formatted(formatter, source)
            && SourceFormattingMojo.sorted(sorter, source);
        assertEquals(
            List.of(), SourceFormattingMojo.javaSources(roots).stream().filter(judged.negate()).toList(),
            "every Java source of the application is formatted and its imports sorted"
        );
    }

    @Test
    @SneakyThrows
    void keepsEveryLineOfAPageALongNameLandsOnWithinThePrintWidth() {
        String name = "A Considerably Longer Application Name";
        StarterRequest request = StarterRequest.of(
            "org.sample", "task-tracker", Optional.of("org.sample.tracker"), Optional.of(name)
        ).aimed(GOAL).owned(REQUEST.owner());
        try (StarterTemplate starter = StarterTemplate.open(StarterCopyTest.class.getClassLoader(), "spring-boot")) {
            StarterCopy.write(starter.root(), this.directory, request, VERSION);
        }

        try (Stream<Path> files = Files.walk(this.directory.resolve("src/main/resources/templates"))) {
            assertEquals(
                List.of(),
                files.filter(Files::isRegularFile).flatMap(StarterCopyTest::lines)
                    .filter(line -> line.contains(name) && line.length() > PRINT_WIDTH).toList(),
                "no line of a page that names the application outgrows the print width"
            );
        }
    }

    @Test
    void writesARootPomThatStatesMetadataOfItsOwnAndPassesTheModelRules() {
        assertEquals(List.of(), modelVerdicts(this.directory, "spring-boot"));
    }

    /**
     * Copies a starter under an owner and reads the pom it writes through the rules a governed root pom answers to.
     *
     * @param directory the directory the application is written into
     * @param name      the starter
     * @return every verdict that found something to object to
     */
    @SneakyThrows
    static List<Findings> modelVerdicts(Path directory, String name) {
        try (StarterTemplate starter = StarterTemplate.open(StarterCopyTest.class.getClassLoader(), name)) {
            StarterCopy.write(starter.root(), directory, REQUEST, VERSION);
        }
        Path pom = directory.resolve("pom.xml");
        ProjectMetadata metadata = metadata(pom);
        return Stream.of(
            new RootMetadataCheck(
                metadata, metadata,
                new MetadataBounds(SpdxLicenses.current(), YEAR, Optional.empty(), List.of())
            ).findings(),
            new PomPortabilityCheck(pom, directory).findings(),
            new PomLayoutCheck(pom).findings(),
            new BuildPracticesCheck(pom, List.of()).findings()
        ).flatMap(List::stream).filter(verdict -> !verdict.clean()).toList();
    }

    @SneakyThrows
    private static ProjectMetadata metadata(Path pom) {
        try (Reader reader = Files.newBufferedReader(pom)) {
            return ProjectFacts.metadata(new MavenXpp3Reader().read(reader));
        }
    }

    @SneakyThrows
    private static Stream<String> lines(Path file) {
        return Files.readAllLines(file).stream();
    }

    @SneakyThrows
    private static boolean mentionsTheStarter(Path file) {
        // Read as ISO-8859-1, which decodes every byte, so an image that is no UTF-8 text reads too. The
        // searched names are ASCII and match alike in both charsets.
        String text = Files.readString(file, StandardCharsets.ISO_8859_1);
        return Stream.of(
            "com.example.starter", "@AIRNESS_VERSION@", "@GROUP_ID@", "@SNAPSHOT_ONLY_", "@NAME@", "@URL@",
            "@ORGANIZATION@", "@LICENSE@", "@INCEPTION_YEAR@", "@SCM_CONNECTION@", StarterCopy.GOAL
        ).anyMatch(text::contains);
    }
}

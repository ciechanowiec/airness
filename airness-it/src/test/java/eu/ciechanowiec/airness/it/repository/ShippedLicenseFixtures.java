package eu.ciechanowiec.airness.it.repository;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The license obligations of what a product ships, read from real dependencies a real shade packs, and the provenance
 * of the binaries it carries. One consumer goes through every step, each on what the one before it left, so every
 * build, archive listing and kept notices file is made once and in this order. The preparation invokes the packaging
 * goals alone, and only the subsequent enforced goal supplies a verdict.
 *
 * <p>javax.inject carries no license file, commons-lang3 carries Apache's at META-INF/LICENSE.txt, logback-core is
 * offered under EPL-2.0 or LGPL-2.1-only, spotbugs-annotations under LGPL-2.1 alone, and language-detector carries
 * its own LICENSE and README.md at the root of its archive.
 */
@UtilityClass
final class ShippedLicenseFixtures {

    private static final String ARCHIVE = "target/consumer-9.4.2.jar";
    private static final String POM = "pom.xml";
    private static final String ARTIFACT_CONTENT = "airness:artifact-content";
    private static final String BUILD_PRACTICES = "airness:build-practices";
    private static final String PROVENANCE = "airness:provenance";
    private static final String NOTICES = "airness:third-party-notices";
    private static final String NOTICES_FILE = "target/airness/notices/THIRD-PARTY-NOTICES.txt";
    private static final String REDUCED_POM = "<createDependencyReducedPom>false</createDependencyReducedPom>";

    private static final String MERGED_FILTERS = "$0<filters><filter><artifact>*:*</artifact>"
        + "<excludes><exclude>META-INF/*.SF</exclude></excludes></filter></filters>";

    private static final String RELOCATION = "$0<relocations><relocation><pattern>edu.umd.cs.findbugs</pattern>"
        + "<shadedPattern>org.sample.shaded.findbugs</shadedPattern></relocation></relocations>";

    private static final String LGPL_DEPENDENCY = """
            <dependency>
              <groupId>com.github.spotbugs</groupId>
              <artifactId>spotbugs-annotations</artifactId>
              <version>4.9.8</version>
              <exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion></exclusions>
            </dependency>
          </dependencies>
        """;

    // A file the build downloads lives only in the build directory, so its module declares it under
    // src/main/downloads.
    private static final String DOWNLOAD_BLOCK = """
          <build>
            <plugins>
              <plugin>
                <groupId>io.github.download-maven-plugin</groupId>
                <artifactId>download-maven-plugin</artifactId>
                <executions>
                  <execution>
                    <id>model</id>
                    <phase>generate-resources</phase>
                    <goals>
                      <goal>wget</goal>
                    </goals>
                    <configuration>
                      <url>https://models.example.invalid/v1/detection.onnx</url>
                      <outputDirectory>${project.build.directory}/models</outputDirectory>
                    </configuration>
                  </execution>
                </executions>
              </plugin>
            </plugins>
          </build>
        """;

    private static final String CODEC_LICENSE = """
        SPDX-FileCopyrightText: 2026 Codec Authors
        SPDX-License-Identifier: Apache-2.0
        """;

    private static final String MODEL_LICENSE = """
        SPDX-FileCopyrightText: 2026 Model Authors
        SPDX-License-Identifier: Apache-2.0
        """;

    /**
     * A build of the consumer, or a listing of its archive, every step of the consumer run on first use.
     *
     * @param id the execution id
     * @return the finished execution
     * @throws IllegalArgumentException when no step of the consumer has the id
     */
    static Execution execution(String id) {
        return Optional.ofNullable(Run.BY_ID.get(id))
            .orElseThrow(() -> new IllegalArgumentException("the shipped-licenses consumer has no execution " + id));
    }

    /**
     * The consumer, which holds the notices, product license and manifest taken out of its first shaded archive as
     * {@code notices.txt}, {@code product.txt} and {@code manifest.txt}.
     *
     * @return the consumer, every step of it run
     */
    static Consumer consumer() {
        return Run.CONSUMER;
    }

    /**
     * The generated notices as the build that declared the WebAssembly module wrote them.
     *
     * @return their text, or nothing when the build wrote none
     */
    static Optional<String> declaredBinaryNotices() {
        return Run.BINARY_NOTICES;
    }

    /**
     * The generated notices as the build that declared the download wrote them.
     *
     * @return their text, or nothing when the build wrote none
     */
    static Optional<String> declaredDownloadNotices() {
        return Run.DOWNLOAD_NOTICES;
    }

    private static final class Run {

        private static final Consumer CONSUMER = shaded(
            Consumer.copy("shipped-licenses").edit(POM, RepositoryFixtures.appended("shipped-shade.xml.fixture")),
            "shipped_build"
        );
        private static final Execution ACCEPT = CONSUMER.maven("shipped_accept", ARTIFACT_CONTENT);
        private static final Execution LISTING = RepositoryFixtures.listing(
            RepositoryFixtures.extracted(CONSUMER, ARCHIVE, "META-INF/THIRD-PARTY-NOTICES.txt", "notices.txt"),
            "shipped_listing", ARCHIVE
        );
        private static final Execution MERGED_FILTERS_RUN = RepositoryFixtures.extracted(
            RepositoryFixtures.extracted(CONSUMER, ARCHIVE, "META-INF/PRODUCT-LICENSE.txt", "product.txt"), ARCHIVE,
            "META-INF/MANIFEST.MF", "manifest.txt"
        ).edit(POM, pom -> pom.replaceFirst(REDUCED_POM, MERGED_FILTERS))
            .maven("shipped_merged_filters", BUILD_PRACTICES);
        // The fixture writes some tags on one line, which the layout rule of the same goal reports, so the appended
        // filter is judged by the absence of its own finding rather than by the exit code.
        private static final Execution APPENDED_FILTERS = CONSUMER
            .edit(POM, pom -> pom.replaceFirst("<filters><filter>", "<filters combine.children=\"append\"><filter>"))
            .maven("shipped_appended_filters", BUILD_PRACTICES);
        private static final Execution GENERIC = shaded(
            CONSUMER.edit(POM, pom -> pom.replaceFirst("(?s)<filters combine.children=\"append\">.*?</filters>", ""))
                .edit(POM, pom -> pom.replaceFirst(REDUCED_POM, "$0<filters combine.self=\"override\"></filters>")),
            "shipped_unfiltered_build"
        ).maven("shipped_generic", ARTIFACT_CONTENT);
        private static final Execution LGPL = shaded(
            CONSUMER.edit(POM, pom -> pom.replaceFirst("<filters combine.self=\"override\"></filters>", "")).edit(
                POM, pom -> pom.replaceFirst("\\s*</dependencies>", "\n" + LGPL_DEPENDENCY.stripTrailing())
            ),
            "shipped_lgpl_build"
        ).maven("shipped_lgpl", ARTIFACT_CONTENT);
        private static final Execution RELOCATED = shaded(
            CONSUMER.edit(POM, pom -> pom.replaceFirst(REDUCED_POM, RELOCATION)), "shipped_relocated_build"
        ).maven("shipped_relocated", ARTIFACT_CONTENT);
        // Without the shade the module is a library, whose archive embeds nothing and so carries no notices.
        private static final Execution LIBRARY_LISTING = RepositoryFixtures.listing(
            CONSUMER.edit(POM, pom -> pom.replaceFirst("(?s)\\s*<build>.*</build>", ""))
                .prepare("shipped_library_build", "--quiet", NOTICES, "jar:jar", "-DskipTests"),
            "shipped_library_listing", ARCHIVE
        );
        private static final Execution LIBRARY = CONSUMER.maven("shipped_library", ARTIFACT_CONTENT);
        private static final Execution BINARY_MISSING = CONSUMER
            .copyFrom(Harness.fixture("document-binaries/module.wasm"), "src/main/resources/codec.wasm")
            .maven("provenance_missing", PROVENANCE);
        private static final Execution BINARY_DECLARED = CONSUMER
            .write("src/main/resources/codec.wasm.license", CODEC_LICENSE)
            .maven("provenance_declared", PROVENANCE, NOTICES);
        private static final Optional<String> BINARY_NOTICES = CONSUMER.read(NOTICES_FILE);
        private static final Execution DOWNLOAD_MISSING = CONSUMER
            .edit(POM, pom -> RepositoryFixtures.beforeEnd(pom, DOWNLOAD_BLOCK))
            .maven("provenance_download_missing", PROVENANCE);
        private static final Execution DOWNLOAD_DECLARED = CONSUMER
            .write("src/main/downloads/detection.onnx.license", MODEL_LICENSE)
            .maven("provenance_download_declared", PROVENANCE, NOTICES);
        private static final Optional<String> DOWNLOAD_NOTICES = CONSUMER.read(NOTICES_FILE);
        private static final Map<String, Execution> BY_ID = Stream.of(
            ACCEPT, LISTING, MERGED_FILTERS_RUN, APPENDED_FILTERS, GENERIC, LGPL, RELOCATED, LIBRARY_LISTING, LIBRARY,
            BINARY_MISSING, BINARY_DECLARED, DOWNLOAD_MISSING, DOWNLOAD_DECLARED
        ).collect(Collectors.toUnmodifiableMap(Execution::id, Function.identity()));

        private static Consumer shaded(Consumer consumer, String id) {
            return consumer.prepare(id, "--quiet", NOTICES, "jar:jar", "shade:shade@repackage", "-DskipTests");
        }
    }
}

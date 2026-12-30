package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import eu.ciechanowiec.airness.maven.report.evidence.RuntimeQueries;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What was read from one image: the packages the scanner listed, and what the scanner leaves out.
 *
 * <p>The scanner names no Node.js and no Java that a base image or a Dockerfile installs from an archive, and it splits
 * the license an Alpine package declares into a list, which loses whether all of the licenses apply or any of them.
 * Both are read from the image's files by the script {@link DockerImages} runs, one tab-separated line each:
 * {@code runtime <name> <path>} for a runtime no package of the distribution owns, and
 * {@code declares <package> <version> <license>} for a package of Alpine. A runtime's version is what the runtime
 * itself printed when the image ran it, since nothing else in an image says it reliably. Its license is the one its
 * project publishes it under. Node.js has one license whoever builds it, while a Java has the license of OpenJDK only
 * when it calls itself an OpenJDK build. Oracle's JDK, for one, comes under terms of its own, so any other Java is
 * listed without a license.
 *
 * @param sbom     the scanner's CycloneDX document
 * @param contents the lines the script printed
 * @param versions what each runtime printed for {@code --version}, by its path
 */
public record ImageListing(JsonNode sbom, String contents, Map<String, String> versions) {

    private static final Pattern FIELD = Pattern.compile("\t");
    private static final String RUNTIME = "runtime";
    private static final String DECLARES = "declares";
    private static final String NAME = "name";
    private static final String VERSION = "version";
    private static final String PURL = "purl";
    private static final int RUNTIME_FIELDS = 3;
    private static final int DECLARED_FIELDS = 4;
    // Each runtime by the name of its executable: how it prints its version, and the package URL it is named by.
    private static final Map<String, Pattern> PRINTED = Map.of(
        "node", Pattern.compile("^v(?<version>\\d+\\.\\d+\\.\\d+\\S*)"),
        "java", Pattern.compile("\\(build (?<version>\\d+(?:\\.\\d+)*(?:\\+\\d+)?)")
    );
    private static final Map<String, String> NAMED = Map.of("node", RuntimeQueries.NODE, "java", RuntimeQueries.JAVA);
    // What a Java prints when it is an OpenJDK build.
    private static final Pattern OPENJDK = Pattern.compile("^OpenJDK Runtime Environment\\b", Pattern.MULTILINE);

    /**
     * Copies the versions, so the listing cannot change after it was read.
     *
     * @param sbom     the scanner's CycloneDX document
     * @param contents the lines the script printed
     * @param versions what each runtime printed for {@code --version}, by its path
     */
    public ImageListing {
        versions = Map.copyOf(versions);
    }

    /**
     * The runtimes the image holds outside its distribution's packages.
     *
     * @param contents the lines the script printed
     * @return their paths in the image
     */
    static List<String> runtimes(String contents) {
        return found(contents).map(List::getLast).toList();
    }

    /**
     * The scanner's document with every runtime as a component of its own, each version once, and with the license of
     * each Alpine package as the expression it declares.
     *
     * @return the document
     * @throws IllegalStateException when a runtime printed no version
     */
    JsonNode document() {
        ObjectNode document = this.sbom.deepCopy();
        Map<List<String>, String> declared = declared(this.contents)
            .filter(line -> LicenseExpression.compound(line.getLast())).collect(
                Collectors.toUnmodifiableMap(
                    line -> line.subList(1, DECLARED_FIELDS - 1), List::getLast, (one, _) -> one
                )
            );
        ArrayNode components = new ObjectMapper().createArrayNode();
        this.sbom.path("components").valueStream().map(component -> licensed(component, declared))
            .forEach(components::add);
        found(this.contents).map(this::runtime).distinct().forEach(components::add);
        document.set("components", components);
        return document;
    }

    private JsonNode runtime(List<String> line) {
        String executable = line.get(1);
        String version = this.version(executable, line.getLast());
        ObjectNode runtime = new ObjectMapper().createObjectNode().put("type", "library").put(NAME, executable)
            .put(VERSION, version).put(
                PURL, NAMED.getOrDefault(executable, "") + '@' + URLEncoder.encode(version, StandardCharsets.UTF_8)
            );
        license(executable, this.versions.getOrDefault(line.getLast(), ""))
            .ifPresent(license -> declare(runtime, license));
        return runtime;
    }

    private static Optional<String> license(String executable, String printed) {
        return "node".equals(executable) ? Optional.of("MIT")
            : Optional.of("GPL-2.0-only WITH Classpath-exception-2.0").filter(_ -> OPENJDK.matcher(printed).find());
    }

    private static void declare(ObjectNode component, String license) {
        component.putArray("licenses").addObject().put("expression", license);
    }

    private String version(String executable, String path) {
        String printed = this.versions.getOrDefault(path, "");
        return Optional.ofNullable(PRINTED.get(executable)).map(pattern -> pattern.matcher(printed))
            .filter(Matcher::find).map(found -> found.group(VERSION)).orElseThrow(
                () -> new IllegalStateException(
                    "The image holds " + path + ", which states no version of " + executable + " when it is asked for"
                        + " one with --version, so its known vulnerabilities cannot be looked up"
                )
            );
    }

    private static JsonNode licensed(JsonNode component, Map<List<String>, String> declared) {
        boolean alpine = component.path(PURL).asText().startsWith("pkg:apk/");
        Optional<String> expression = Optional
            .ofNullable(declared.get(List.of(component.path(NAME).asText(), component.path(VERSION).asText())))
            .filter(_ -> alpine);
        if (expression.isEmpty()) {
            return component;
        }
        ObjectNode licensed = component.deepCopy();
        declare(licensed, expression.orElseThrow());
        return licensed;
    }

    // Every runtime line. One that isn't whole would leave a runtime out unseen, so it fails the listing.
    private static Stream<List<String>> found(String contents) {
        return contents.lines().map(line -> List.of(FIELD.split(line, -1)))
            .filter(line -> RUNTIME.equals(line.getFirst())).map(ImageListing::whole);
    }

    private static List<String> whole(List<String> line) {
        if (line.size() != RUNTIME_FIELDS) {
            throw new IllegalStateException("The files of the image name a runtime that cannot be read: " + line);
        }
        return line;
    }

    private static Stream<List<String>> declared(String contents) {
        return contents.lines().map(line -> List.of(FIELD.split(line, -1)))
            .filter(line -> line.size() == DECLARED_FIELDS && DECLARES.equals(line.getFirst()));
    }
}

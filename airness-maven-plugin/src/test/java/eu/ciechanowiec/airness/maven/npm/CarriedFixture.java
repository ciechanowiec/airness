package eu.ciechanowiec.airness.maven.npm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.maven.NpmFixture;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;

/**
 * A module whose node project ships {@code left-pad}, and the evidence of what that package carries.
 *
 * @param directory a temporary directory
 */
record CarriedFixture(Path directory) {

    static final String MIT = "MIT";
    static final String RELEASE = "1.0.0";
    static final String LICENSE = "LICENSE";
    static final String BUSBOY = "pkg:npm/busboy?carried_by=left-pad%401.3.0&path=dist/busboy";
    private static final String NOTICES = "notices";
    private static final String PACKAGES = "packages";
    private static final ObjectMapper JSON = new ObjectMapper();

    // Git names the working tree by its real path, which a temporary directory can hide behind a link.
    @SneakyThrows
    Path base() {
        return this.directory.toRealPath();
    }

    NpmEvidence evidence(JsonNode... copies) {
        return NpmEvidence.of(this.module(copies)).getFirst();
    }

    MavenProject module(JsonNode... copies) {
        MavenProject project = NpmFixture.module(this.base(), true);
        this.write(copies);
        return project;
    }

    void write(JsonNode... copies) {
        this.save(listing(copies));
    }

    void write(Consumer<ObjectNode> change, JsonNode... copies) {
        ObjectNode evidence = listing(copies);
        change.accept(evidence);
        this.save(evidence);
    }

    @SneakyThrows
    private void save(ObjectNode evidence) {
        Files.writeString(
            this.base().resolve("target/airness/node/projects/web").resolve(CarriedPackages.FILE), evidence.toString()
        );
    }

    @SneakyThrows
    private static ObjectNode listing(JsonNode... copies) {
        ObjectNode evidence = (ObjectNode) JSON.readTree(NpmFixture.CARRIED);
        Stream.of(copies).forEach(evidence.withArrayProperty(PACKAGES)::add);
        return evidence;
    }

    static ObjectNode build(String member, String standalone) {
        ObjectNode build = JSON.createObjectNode().put("member", member).put("standalone", standalone);
        build.putArray("unmapped").add("static");
        build.putArray(PACKAGES);
        return build;
    }

    static ObjectNode copy(String name, String version, String license, String path) {
        ObjectNode copy = JSON.createObjectNode().put("name", name).put("version", version).put("license", license)
            .put("carrier", "left-pad@1.3.0").put("path", path).put("merged", false);
        copy.putObject(NOTICES);
        return copy;
    }

    static ObjectNode copy(String name, String license, String path) {
        return copy(name, RELEASE, license, path);
    }

    static ObjectNode busboy(String text) {
        return noticed(copy("busboy", "", "", "dist/busboy"), text);
    }

    static ObjectNode noticed(ObjectNode copy, String text) {
        copy.putObject(NOTICES).put(LICENSE, text);
        return copy;
    }

    static String mit() {
        return "Copyright Sample Author. All rights reserved.\n\n" + text(MIT);
    }

    static String text(String identifier) {
        return SpdxLicenses.text(identifier).orElseThrow();
    }

    static NpmPackage named(List<NpmPackage> packages, String purl) {
        return packages.stream().filter(each -> purl.equals(each.purl())).findFirst().orElseThrow();
    }

    static JsonNode component(JsonNode sbom, String reference) {
        return sbom.path("components").valueStream().filter(each -> reference.equals(each.path("bom-ref").asText()))
            .findFirst().orElseThrow();
    }
}

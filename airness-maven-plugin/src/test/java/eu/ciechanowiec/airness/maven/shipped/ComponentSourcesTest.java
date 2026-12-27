package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A component without a license file of its own is named with the copyright lines of its source, and one whose
 * sources could not be resolved is named with that fact rather than failing the build.
 */
class ComponentSourcesTest {

    private static final String RESOLVE = "resolveArtifact";
    private static final String SOURCES = "sources";
    private static final String JAR = "jar";
    private static final String HEADING = "Copyright notices in the component's source";
    private static final Artifact ASM = new DefaultArtifact(
        "org.ow2.asm", "asm", "9.8", "runtime", JAR, "", new DefaultArtifactHandler(JAR)
    );

    @TempDir
    private Path directory;

    @Test
    void readsTheSourceOnlyOfAComponentUnderALicenseWhoseConditionIsItsCopyrightNotice() {
        ReportLicensePolicy policy = new ReportLicensePolicy(
            Set.of("MIT", "BSD-3-Clause", "Apache-2.0", "ISC"), Map.of("The MIT License", "MIT")
        );
        assertTrue(ShippedInventory.copyrighted(policy, List.of("The MIT License")));
        assertTrue(ShippedInventory.copyrighted(policy, List.of("BSD-3-Clause")));
        assertTrue(ShippedInventory.copyrighted(policy, List.of("ISC")));
        assertFalse(ShippedInventory.copyrighted(policy, List.of("Apache-2.0")));
        assertFalse(ShippedInventory.copyrighted(policy, List.of("Apache-2.0", "MIT")), "Apache is chosen");
        assertFalse(ShippedInventory.copyrighted(policy, List.of("SSPL-1.0")), "a refused one has no choice");
    }

    @Test
    @SneakyThrows
    void namesTheCopyrightLinesOfTheResolvedSources() {
        Path sources = this.directory.resolve("asm-9.8-sources.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(sources))) {
            zip.putNextEntry(new ZipEntry("org/objectweb/asm/ClassReader.java"));
            zip.write(
                "// Copyright (c) 2000-2011 INRIA, France Telecom\npackage asm;\n".getBytes(StandardCharsets.UTF_8)
            );
            zip.closeEntry();
        }
        assertEquals(
            Map.of(
                HEADING, """
                    Stated in the leading comments of the source files in org.ow2.asm:asm:jar:sources:9.8:

                    Copyright (c) 2000-2011 INRIA, France Telecom\
                    """
            ),
            ComponentSources.copyrights(ASM, Optional.of(sources), new SystemStreamLog())
        );
    }

    // The fake repositories hold the sources classifier only, as Maven Central does for a component that has them.
    @Test
    @SneakyThrows
    void resolvesTheSourcesClassifierFromTheProjectRepositories() {
        Path sources = Files.writeString(this.directory.resolve("asm-9.8-sources.jar"), "not an archive");
        assertEquals(
            Map.of(
                HEADING, "The leading comments of the source files in org.ow2.asm:asm:jar:sources:9.8 state no"
                    + " copyright line."
            ),
            sources(request -> held(request, sources)).copyrights(ASM)
        );
    }

    @Test
    void namesASourcesArtifactTheRepositoriesDoNotHold() {
        assertEquals(
            Map.of(
                HEADING, "The sources artifact org.ow2.asm:asm:jar:sources:9.8 could not be resolved, so no copyright"
                    + " line of the component was read."
            ),
            sources(ComponentSourcesTest::missing).copyrights(ASM)
        );
    }

    @Test
    void namesASourcesArtifactItCouldNotResolveWithoutFailing() {
        assertEquals(
            Map.of(
                HEADING, "The sources artifact org.ow2.asm:asm:jar:sources:9.8 could not be resolved, so no copyright"
                    + " line of the component was read."
            ),
            ComponentSources.copyrights(ASM, Optional.empty(), new SystemStreamLog())
        );
    }

    private static ComponentSources sources(Function<ArtifactRequest, ArtifactResult> resolution) {
        RepositorySystem repositories = (RepositorySystem) Proxy.newProxyInstance(
            ComponentSourcesTest.class.getClassLoader(), new Class<?>[] {RepositorySystem.class},
            (_, method, arguments) -> RESOLVE.equals(method.getName())
                ? resolution.apply((ArtifactRequest) arguments[1]) : unsupported(method)
        );
        RepositorySystemSession session = (RepositorySystemSession) Proxy.newProxyInstance(
            ComponentSourcesTest.class.getClassLoader(), new Class<?>[] {RepositorySystemSession.class},
            (_, method, _) -> unsupported(method)
        );
        return new ComponentSources(repositories, session, List.of(), new SystemStreamLog());
    }

    private static ArtifactResult held(ArtifactRequest request, Path file) {
        boolean sources = SOURCES.equals(request.getArtifact().getClassifier())
            && JAR.equals(request.getArtifact().getExtension());
        return sources ? new ArtifactResult(request).setArtifact(request.getArtifact().setPath(file))
            : missing(request);
    }

    @SneakyThrows
    private static ArtifactResult missing(ArtifactRequest request) {
        throw new ArtifactResolutionException(List.of(new ArtifactResult(request)));
    }

    private static Object unsupported(Method method) {
        throw new UnsupportedOperationException(method.getName());
    }
}

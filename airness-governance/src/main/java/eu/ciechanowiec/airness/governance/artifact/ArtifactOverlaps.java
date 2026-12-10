package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Two dependencies that carry a resource under one name, with different bytes, both reach the product.
 *
 * <p>A packaging plugin that merges dependencies into one archive can keep only one entry of a name. Where two
 * dependencies carry different bytes under it, the plugin keeps whichever it read first and says so in a warning the
 * build goes past, and the dependency whose copy was dropped goes on running against the other one's. Two copies with
 * the same bytes lose nothing, and a resource a transformer merged holds bytes neither dependency carries, so neither
 * is reported. What is reported is an archive entry whose bytes are exactly one of several different copies the
 * dependencies carry: the silent choice of one.
 *
 * <p>Classes are left to the duplicate-class rule the dependencies already answer to, and the legal and documentation
 * files {@link ForeignFiles} names to the license rules, which refuse them at these paths whoever supplied them.
 */
public final class ArtifactOverlaps {

    private static final Set<String> GENERATED = Set.of(
        "META-INF/MANIFEST.MF", ForeignFiles.META + ThirdPartyNotices.FILE, ForeignFiles.META + ProductLicense.FILE
    );

    private final Path artifact;
    private final ModuleOutput output;
    private final List<Path> vendored;

    /**
     * Creates the reading of one finished archive against the dependency archives it was built from.
     *
     * @param artifact the JAR to inspect
     * @param output   the compiled output of the module that produced it, whose entries are the module's own
     * @param vendored the archives of the resolved dependencies a packaging plugin can copy into the JAR
     */
    public ArtifactOverlaps(Path artifact, ModuleOutput output, Collection<Path> vendored) {
        this.artifact = artifact;
        this.output = output;
        this.vendored = List.copyOf(vendored);
    }

    /**
     * The one rule, with one offence per resource of which the archive kept one of several different copies.
     *
     * @return the verdict
     * @throws UncheckedIOException when the archive or a dependency archive cannot be read
     */
    public List<Findings> findings() {
        Map<String, Map<String, Set<String>>> copies = this.copies();
        Set<String> own = ArtifactContentCheck.relativeFiles(this.output.main());
        List<String> offences = new ArrayList<>();
        try (JarFile jar = new JarFile(this.artifact.toFile())) {
            for (JarEntry entry : jar.stream().filter(entry -> !entry.isDirectory()).toList()) {
                Optional<Map<String, Set<String>>> carried = Optional.ofNullable(copies.get(entry.getName()))
                    .filter(_ -> !own.contains(entry.getName()));
                if (carried.isPresent()) {
                    kept(entry.getName(), digest(jar, entry), carried.get()).ifPresent(offences::add);
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not inspect artifact " + this.artifact, exception);
        }
        return List.of(
            new Findings(
                "Dependency resources of which the archive kept one copy (merge them with a shade transformer, leave"
                    + " all but one out with a filter, or drop one of the dependencies)",
                offences.stream().sorted().toList()
            )
        );
    }

    // The offence of an entry whose bytes are one of the different copies, and none for bytes a transformer merged.
    private static Optional<String> kept(String name, String digest, Map<String, Set<String>> carried) {
        return Optional.ofNullable(carried.get(digest)).map(
            chosen -> "%s: the archive keeps the copy of %s and drops the different one of %s".formatted(
                name, String.join(", ", chosen), String.join(", ", dropped(carried, digest))
            )
        );
    }

    private static Set<String> dropped(Map<String, Set<String>> carried, String digest) {
        Set<String> dropped = new TreeSet<>();
        carried.entrySet().stream().filter(copy -> !copy.getKey().equals(digest))
            .forEach(copy -> dropped.addAll(copy.getValue()));
        return dropped;
    }

    // The resources several dependencies carry with different bytes: name, then digest, then the archives.
    private Map<String, Map<String, Set<String>>> copies() {
        Map<String, Map<String, Set<String>>> copies = this.vendored.stream().flatMap(ArtifactOverlaps::carried)
            .collect(
                Collectors.groupingBy(
                    Copy::name, TreeMap::new,
                    Collectors.groupingBy(
                        Copy::digest, TreeMap::new, Collectors.mapping(
                            Copy::archive, Collectors.toCollection(TreeSet::new)
                        )
                    )
                )
            );
        copies.values().removeIf(byDigest -> byDigest.size() < 2);
        return copies;
    }

    private static Stream<Copy> carried(Path archive) {
        String name = String.valueOf(archive.getFileName());
        try (JarFile jar = new JarFile(archive.toFile())) {
            return jar.stream().filter(ArtifactOverlaps::resource)
                .map(entry -> new Copy(entry.getName(), digested(jar, entry), name)).toList().stream();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read dependency archive " + archive, exception);
        }
    }

    private static String digested(JarFile jar, JarEntry entry) {
        try {
            return digest(jar, entry);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + entry.getName() + " of " + jar.getName(), exception);
        }
    }

    // A file this rule reads, rather than a class, a generated file or a foreign file another rule judges.
    private static boolean resource(JarEntry entry) {
        return !entry.isDirectory() && !judgedElsewhere(entry.getName());
    }

    private static boolean judgedElsewhere(String name) {
        return name.endsWith(ModuleOutput.CLASS_SUFFIX) || GENERATED.contains(name) || ForeignFiles.foreign(name);
    }

    private static String digest(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The runtime offers no SHA-256", exception);
        }
    }

    /*
     * One copy of a resource: its name, the digest of its bytes and the dependency archive that carries it.
     */
    private record Copy(String name, String digest, String archive) {
    }
}

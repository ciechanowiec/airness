package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The license obligations a finished archive meets for the dependencies it embeds.
 *
 * <p>A packaging plugin that copies dependencies into the archive copies their license files without understanding
 * them. One dependency's {@code META-INF/LICENSE} then sits where a reader looks for the product's own license, two
 * of them overwrite each other, and a dependency's leftover {@code THIRD-PARTY.txt} states what is no longer true. A
 * dependency's license file at the archive root or directly in {@code META-INF} is therefore refused: the generated
 * notices carry each of those texts under the component that supplied it.
 *
 * <p>An archive that embeds dependency bytes, whether as whole nested archives or as their entries, carries the
 * generated notices, byte for byte, at {@code META-INF/THIRD-PARTY-NOTICES.txt}, under Spring Boot's
 * {@code BOOT-INF/classes/} or not.
 *
 * <p>A dependency the GNU Lesser General Public License binds may ship only as its own unmodified file, which a
 * recipient can replace with a modified version. A nested archive is one. Its entries merged into this archive are
 * not, and entries renamed under another package, as a relocating plugin renames them, are a modified library. A
 * rename is recognized from the packaging's relocation patterns, and from a class of the library found beneath a
 * prefix of its own, which a relocation that prepends a package leaves.
 */
public final class ArtifactLicensing {

    private static final String META = "META-INF/";
    private static final String NOTICES = ThirdPartyNotices.FILE;
    private static final String BOOT = ArtifactContentCheck.BOOT_CLASSES;
    private static final List<String> NOTICE_ENTRIES = List.of(META + NOTICES, BOOT + META + NOTICES);
    private static final Pattern LICENSE_FILE = Pattern.compile(
        "(?i)(?:licen[cs]e|notice|copying|third[-_]?party|dependencies)(?:[-_][a-z0-9]{1,20}){0,3}"
            + "(?:\\.(?:txt|md|markdown|rst|html|mit|bsd|apache))?"
    );
    private static final Pattern UNRELOCATED = Pattern.compile("BOOT-INF/classes/|META-INF/versions/\\d+/");
    private static final String SEPARATOR = "/";

    private final Path artifact;
    private final ModuleOutput output;
    private final ArtifactNotices notices;

    /**
     * Creates the license reading of one finished module artifact.
     *
     * @param artifact the JAR to inspect
     * @param output   the compiled output of the module that produced it, whose bytes are the module's own
     * @param notices  what the build generated, and the third-party dependency archives
     */
    public ArtifactLicensing(Path artifact, ModuleOutput output, ArtifactNotices notices) {
        this.artifact = artifact;
        this.output = output;
        this.notices = notices;
    }

    /**
     * Every license rule and the entries that break it.
     *
     * @return the findings
     */
    public List<Findings> findings() {
        if (this.notices.thirdParty().isEmpty()) {
            return List.of();
        }
        return this.judged(this.files(), new ArtifactDependencies(this.notices.thirdParty()));
    }

    private List<ShippedEntry> files() {
        Set<String> main = ArtifactContentCheck.relativeFiles(this.output.main());
        try (JarFile jar = new JarFile(this.artifact.toFile())) {
            List<ShippedEntry> files = new ArrayList<>();
            for (JarEntry entry : jar.stream().filter(entry -> !entry.isDirectory()).toList()) {
                files.add(shipped(jar, entry, main));
            }
            return files;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not inspect artifact " + this.artifact, exception);
        }
    }

    private static ShippedEntry shipped(JarFile jar, JarEntry entry, Set<String> main) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            String name = entry.getName();
            boolean compiled = main.contains(name);
            boolean relocated = name.startsWith(BOOT) && main.contains(name.substring(BOOT.length()));
            boolean own = compiled || relocated;
            return new ShippedEntry(name, new String(input.readAllBytes(), StandardCharsets.ISO_8859_1), own);
        }
    }

    private List<Findings> judged(Collection<ShippedEntry> files, ArtifactDependencies supplied) {
        List<ShippedEntry> vendored = files.stream().filter(entry -> !entry.own())
            .filter(entry -> supplied.supplies(entry.name(), entry.content())).toList();
        return List.of(
            new Findings(
                "Third-party license files at a generic archive path (exclude them from repackaging; the generated "
                    + NOTICES + " carries their texts)",
                vendored.stream().map(ShippedEntry::name).filter(ArtifactLicensing::generic).toList()
            ),
            new Findings(
                "Embedded dependencies without the generated third-party notices", this.unnoticed(files, supplied)
            ),
            new Findings(
                "LGPL code merged into the archive rather than shipped as its own unmodified file", this.merged(files)
            )
        );
    }

    private static boolean generic(String name) {
        String local = name.startsWith(META) ? name.substring(META.length()) : name;
        return !local.contains(SEPARATOR) && LICENSE_FILE.matcher(local).matches();
    }

    private List<String> unnoticed(Collection<ShippedEntry> files, ArtifactDependencies supplied) {
        return embedded(files, supplied).map(entry -> this.unnoticed(files, entry)).orElse(List.of());
    }

    private List<String> unnoticed(Collection<ShippedEntry> files, String embedded) {
        if (this.notices.notices().isEmpty()) {
            return List.of(
                embedded + ": the archive embeds dependencies, but the build generated no notices for it,"
                    + " which it does for a module that repackages with the shade, assembly or Spring Boot plugin"
            );
        }
        return this.carried(files) ? List.of() : List.of(
            META + NOTICES + " is missing or differs from the generated target/airness/notices/" + NOTICES
                + ", though the archive embeds dependencies such as " + embedded
        );
    }

    private static Optional<String> embedded(Collection<ShippedEntry> files, ArtifactDependencies supplied) {
        return files.stream().filter(entry -> !entry.own())
            .filter(entry -> supplied.nested(entry.content()) || dependencyCode(entry, supplied))
            .map(ShippedEntry::name).findFirst();
    }

    private boolean carried(Collection<ShippedEntry> files) {
        String expected = new String(
            this.notices.notices().getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1
        );
        return files.stream().anyMatch(
            entry -> NOTICE_ENTRIES.contains(entry.name()) && entry.content().equals(expected)
        );
    }

    private static boolean dependencyCode(ShippedEntry entry, ArtifactDependencies supplied) {
        return !entry.name().startsWith(META) && supplied.supplies(entry.name(), entry.content());
    }

    private List<String> merged(Collection<ShippedEntry> files) {
        Set<String> names = files.stream().filter(entry -> !entry.own()).map(ShippedEntry::name)
            .collect(Collectors.toUnmodifiableSet());
        return this.notices.lgplOnly().entrySet().stream().sorted(Map.Entry.comparingByValue())
            .flatMap(library -> this.merged(names, library.getKey(), library.getValue()).stream()).toList();
    }

    private Optional<String> merged(Set<String> names, Path archive, String coordinate) {
        Set<String> library = classesAndResources(archive);
        return this.patterned(library, coordinate).or(() -> shaded(names, library, coordinate))
            .or(() -> renamed(names, library, coordinate));
    }

    private static Optional<String> shaded(Set<String> names, Set<String> library, String coordinate) {
        return library.stream().filter(names::contains).sorted().findFirst()
            .map(entry -> coordinate + ": its entries are shaded into the archive, such as " + entry);
    }

    private Optional<String> patterned(Set<String> library, String coordinate) {
        return this.notices.relocations().stream()
            .filter(prefix -> library.stream().anyMatch(name -> name.startsWith(prefix))).sorted().findFirst()
            .map(prefix -> coordinate + ": the packaging relocates its classes under " + prefix);
    }

    private static Optional<String> renamed(Set<String> names, Set<String> library, String coordinate) {
        Set<String> classes = library.stream()
            .filter(name -> name.endsWith(ModuleOutput.CLASS_SUFFIX) && name.contains(SEPARATOR))
            .collect(Collectors.toUnmodifiableSet());
        return names.stream().filter(name -> name.endsWith(ModuleOutput.CLASS_SUFFIX))
            .filter(name -> relocated(name, classes))
            .sorted().findFirst()
            .map(name -> coordinate + ": its classes are relocated into the archive, such as " + name);
    }

    // The name carries one of the library's classes beneath a package prefix of its own.
    private static boolean relocated(String name, Set<String> classes) {
        return IntStream.range(0, name.length()).filter(index -> name.startsWith(SEPARATOR, index))
            .anyMatch(
                index -> classes.contains(name.substring(index + 1))
                    && !UNRELOCATED.matcher(name.substring(0, index + 1)).matches()
            );
    }

    private static Set<String> classesAndResources(Path archive) {
        try (JarFile jar = new JarFile(archive.toFile())) {
            return jar.stream().filter(entry -> !entry.isDirectory()).map(JarEntry::getName)
                .filter(name -> !name.startsWith(META)).collect(Collectors.toUnmodifiableSet());
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read dependency archive " + archive, exception);
        }
    }

    /*
     * One file entry of the finished archive: its name, its bytes each as the ISO-8859-1 character of the same value,
     * and whether this module compiled it.
     */
    private record ShippedEntry(String name, String content, boolean own) {
    }
}

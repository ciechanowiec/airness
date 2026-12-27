package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import org.jspecify.annotations.Nullable;

/**
 * The third-party files an archive packs itself, such as a font or a model, travel with their license.
 *
 * <p>Such a file comes from no package manager, so only its declaration says whose it is. The declaration lies beside
 * the file in the archive, whichever module packed it, and the notices of the product name the file. A library's
 * archive carries no notices of its dependencies, which it doesn't embed, so it carries notices of the files it packs
 * itself in a directory of its own.
 */
public final class DeclaredContent {

    private static final String NOTICES = ForeignFiles.META + ThirdPartyNotices.FILE;

    private final Archives archives;
    private final Declared declared;
    private final boolean attached;

    /**
     * Creates the reading of one finished archive.
     *
     * @param archives the JAR to inspect and the archives its content can come from
     * @param declared what the module and its notices say of the files
     * @param attached whether the JAR is one the module attaches beside its own, which can hold a part of the output
     */
    public DeclaredContent(Archives archives, Declared declared, boolean attached) {
        this.archives = archives;
        this.declared = declared;
        this.attached = attached;
    }

    /**
     * Every rule and the files that break it.
     *
     * @return the verdicts
     * @throws UncheckedIOException when an archive cannot be read
     */
    public List<Findings> findings() {
        try (JarFile jar = new JarFile(this.archives.artifact().toFile())) {
            return List.of(
                new Findings(
                    "Third-party files packed without their declaration (pack <file>" + ProvenanceCheck.SIDECAR
                        + " beside each, as the module declares it)",
                    this.undeclared(jar)
                ),
                new Findings("Third-party files the product packs and its notices do not name", this.unnamed()),
                new Findings(
                    "Library notices of the third-party files it packs that the archive lacks or changed",
                    this.unnoticed(jar)
                )
            );
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not inspect artifact " + this.archives.artifact(), exception);
        }
    }

    // The declared files the archive carries. Only their names are read, since a model can be larger than the heap.
    private List<String> packed(JarFile jar) {
        return this.declared.packed().keySet().stream().filter(file -> entry(jar, file).isPresent()).sorted().toList();
    }

    private List<String> undeclared(JarFile jar) throws IOException {
        List<String> undeclared = new ArrayList<>();
        for (String file : this.packed(jar)) {
            if (!holds(jar, file + ProvenanceCheck.SIDECAR, this.declared.packed().get(file))) {
                undeclared.add(file);
            }
        }
        return List.copyOf(undeclared);
    }

    private List<String> unnoticed(JarFile jar) throws IOException {
        List<String> packed = this.packed(jar);
        boolean generated = !this.declared.notices().isEmpty() || entry(jar, NOTICES).isPresent();
        if (!generated) {
            return packed.stream().map(file -> file + ": the archive carries no notices").toList();
        }
        return this.attached && packed.isEmpty() ? List.of() : this.changed(jar);
    }

    private List<String> changed(JarFile jar) throws IOException {
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> notices : new TreeMap<>(this.declared.notices()).entrySet()) {
            if (!holds(jar, notices.getKey(), notices.getValue())) {
                changed.add(notices.getKey());
            }
        }
        return List.copyOf(changed);
    }

    private static boolean holds(JarFile jar, String name, @Nullable String text) throws IOException {
        Optional<ZipEntry> entry = entry(jar, name);
        return entry.isPresent() && Sidecars.text(jar, entry.get()).equals(text);
    }

    // An entry where the archive plugin packs it, or where Spring Boot moves it.
    private static Optional<ZipEntry> entry(JarFile jar, String name) {
        return Stream.of(name, ArtifactContentCheck.BOOT_CLASSES + name)
            .flatMap(each -> Stream.ofNullable(jar.getEntry(each))).findFirst();
    }

    // The dependencies are read only when a file is left to explain, because that reads every byte of them.
    private List<String> unnamed() throws IOException {
        Map<String, ProvenanceCheck.Declaration> unnamed = new TreeMap<>();
        for (Path archive : this.archives.shipping()) {
            unnamed.putAll(this.unnamed(archive));
        }
        if (unnamed.isEmpty()) {
            return List.of();
        }
        ArtifactDependencies supplied = new ArtifactDependencies(this.archives.thirdParty());
        return unnamed.entrySet().stream()
            .filter(file -> !supplied.supplies(file.getKey() + ProvenanceCheck.SIDECAR, bytes(file.getValue())))
            .map(Map.Entry::getKey).toList();
    }

    private Map<String, ProvenanceCheck.Declaration> unnamed(Path archive) throws IOException {
        Map<String, ProvenanceCheck.Declaration> unnamed = new TreeMap<>();
        try (JarFile jar = new JarFile(archive.toFile())) {
            for (Map.Entry<String, ProvenanceCheck.Declaration> file : Sidecars.of(archive).entrySet()) {
                boolean own = this.declared.licenses().contains(file.getValue().license());
                if (!own && !this.named(jar, file.getKey())) {
                    unnamed.put(file.getKey(), file.getValue());
                }
            }
        }
        return unnamed;
    }

    // A file name says nothing about whose file it is, so a file is known by its digest wherever one was recorded.
    private boolean named(JarFile jar, String file) throws IOException {
        String name = file.substring(file.lastIndexOf('/') + 1);
        if (this.declared.named().contains(name)) {
            return true;
        }
        try (InputStream content = jar.getInputStream(jar.getEntry(file))) {
            return this.declared.named().contains(FileDigest.of(content));
        }
    }

    private static String bytes(ProvenanceCheck.Declaration declaration) {
        return new String(declaration.text().getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    /**
     * The archives a finished JAR is read against.
     *
     * @param artifact   the JAR to inspect
     * @param siblings   the archives of the project's own group inside the product
     * @param thirdParty the archives of the other dependencies, whose files their own notices answer for
     */
    public record Archives(Path artifact, List<Path> siblings, List<Path> thirdParty) {

        /**
         * Copies both lists, so the archives cannot change after they were named.
         *
         * @param artifact   the JAR to inspect
         * @param siblings   the archives of the project's own group
         * @param thirdParty the archives of the other dependencies
         */
        public Archives {
            siblings = List.copyOf(siblings);
            thirdParty = List.copyOf(thirdParty);
        }

        private List<Path> shipping() {
            return Stream.concat(Stream.of(this.artifact), this.siblings.stream()).toList();
        }
    }

    /**
     * What a module and its notices say of the third-party files its product packs.
     *
     * @param packed   the declaration of each file the module's compiled output packs, by its path there
     * @param named    the files the module's notices name, each by its SHA-256 or, where no digest is known, by its
     *                 file name
     * @param licenses the project's own licenses, a file under one of which is the project's own work
     * @param notices  the notices a library carries of what it packs, by entry name, empty for any other module
     */
    public record Declared(
        Map<String, String> packed, Set<String> named, List<String> licenses, Map<String, String> notices
    ) {

        /**
         * Copies every collection, so the declared content cannot change after it was read.
         *
         * @param packed   the packed files
         * @param named    the named files
         * @param licenses the project's own licenses
         * @param notices  the library's notices
         */
        public Declared {
            packed = Map.copyOf(packed);
            named = Set.copyOf(named);
            licenses = List.copyOf(licenses);
            notices = Map.copyOf(notices);
        }
    }
}

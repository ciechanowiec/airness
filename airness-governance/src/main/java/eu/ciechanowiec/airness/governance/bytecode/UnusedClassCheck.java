package eu.ciechanowiec.airness.governance.bytecode;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.classfile.attribute.ModuleExportInfo;
import java.lang.classfile.attribute.NestHostAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Fails on a production class that no production entry point reaches: code that an edit left behind, which its old
 * tests still run, so nothing else would ever report it.
 *
 * <p>It reads the compiled classes of one module. Each top-level class and the classes nested in it are one unit,
 * and a unit is reached when a reached unit names it anywhere in its class files: as a type it uses, in a descriptor
 * or a generic signature, as a class an annotation names, or as a string such as one handed to
 * {@link Class#forName(String)}. The units production starts of its own accord are the roots, as
 * {@link EntryPoints} names them, so a class a framework such as Spring wires up counts as used without a caller in
 * the code. Test classes are never roots, so a class only tests reach fails too: test it through the production code
 * that uses it, or remove it.
 *
 * <p>The compiler copies a constant into the class that reads it, and keeps no annotation of source retention in
 * the class that carries it, so a class whose use may leave no trace in a class file counts as reached while another
 * source file of the module names it.
 */
public final class UnusedClassCheck {

    private static final String HEADLINE = "Production classes no production entry point reaches (test each through"
        + " the production code that uses it, or remove it)";
    private static final String JAVA_SUFFIX = ".java";
    private static final String MODULE_INFO = "module-info";
    private static final String PACKAGE_INFO = "package-info";
    private static final Pattern WORD = Pattern.compile("[A-Za-z_$][\\w$]*");
    // A file beside the classes larger than this is data, such as an image or an archive, rather than a text that
    // names a class.
    private static final long LARGEST_TEXT = 4L * 1024 * 1024;

    private final Path classes;
    private final List<Path> sources;
    private final boolean application;

    /**
     * Names the module to judge.
     *
     * @param classes     the compiled production classes, with the files the build copied beside them
     * @param sources     the production source roots
     * @param application whether the module is an application, which declares no public interface, rather than a
     *                    library whose public classes others use
     */
    public UnusedClassCheck(Path classes, Collection<Path> sources, boolean application) {
        this.classes = classes;
        this.sources = List.copyOf(sources);
        this.application = application;
    }

    /**
     * The verdict over the module's production classes.
     *
     * @return the top-level classes no production entry point reaches, by their binary names
     */
    public Findings findings() {
        List<ClassModel> models = ModuleOutput.files(this.classes, ModuleOutput.CLASS_SUFFIX).stream()
            .map(UnusedClassCheck::parse).toList();
        List<ClassModel> types = models.stream().filter(Predicate.not(UnusedClassCheck::described)).toList();
        return new Findings(HEADLINE, types.isEmpty() ? this.uncompiled() : this.unreached(models, types));
    }

    // A module whose sources produced no class at all, which a misplaced output directory would leave unjudged.
    private List<String> uncompiled() {
        return javaSources().findAny()
            .map(_ -> List.of("production Java sources produced no class files under " + this.classes))
            .orElseGet(List::of);
    }

    private List<String> unreached(List<ClassModel> models, List<ClassModel> types) {
        Map<String, String> hosts = types.stream().collect(
            Collectors.toUnmodifiableMap(model -> model.thisClass().asInternalName(), UnusedClassCheck::host)
        );
        Map<String, ClassNest> nests = types.stream().collect(Collectors.groupingBy(UnusedClassCheck::host))
            .entrySet().stream().collect(
                Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> new ClassNest(entry.getKey(), entry.getValue())
                )
            );
        Set<String> roots = new EntryPoints(nests, hosts).of(named(this.classes), this.application, exported(models));
        Set<String> reached = reach(roots, nests, hosts);
        Set<String> written = this.writtenNames();
        return nests.values().stream()
            .filter(nest -> !reached.contains(nest.host()))
            .filter(nest -> !(nest.inlinable() && written.contains(nest.simpleName())))
            .map(ClassNest::binaryName).sorted().toList();
    }

    // Every unit a root reaches, the roots among them.
    private static Set<String> reach(Set<String> roots, Map<String, ClassNest> nests, Map<String, String> hosts) {
        Set<String> reached = new HashSet<>(roots);
        Deque<String> pending = new ArrayDeque<>(roots);
        while (!pending.isEmpty()) {
            Objects.requireNonNull(nests.get(pending.pop())).references()
                .flatMap(name -> Optional.ofNullable(hosts.get(name)).stream())
                .filter(reached::add).forEach(pending::push);
        }
        return reached;
    }

    /**
     * The candidate class names every file beside a module's classes holds, such as a service registration or a
     * plugin descriptor that names the class a framework starts.
     *
     * @param classes the compiled classes, with the files the build copied beside them
     * @return the candidates
     */
    static Stream<String> named(Path classes) {
        return ModuleOutput.files(classes, "").stream()
            .filter(file -> !file.toString().endsWith(ModuleOutput.CLASS_SUFFIX)).filter(UnusedClassCheck::text)
            .flatMap(file -> ClassNest.names(read(file)));
    }

    // Every word written in a production source file, other than the name of the file's own class.
    private Set<String> writtenNames() {
        return javaSources().flatMap(UnusedClassCheck::words)
            .collect(Collectors.toUnmodifiableSet());
    }

    private static Stream<String> words(Path file) {
        String own = String.valueOf(file.getFileName()).replace(JAVA_SUFFIX, "");
        return WORD.matcher(read(file)).results().map(MatchResult::group).filter(name -> !name.equals(own));
    }

    // The packages a module descriptor exports, when the module has one.
    private static Optional<Set<String>> exported(List<ClassModel> models) {
        return models.stream().flatMap(model -> model.findAttribute(Attributes.module()).stream())
            .findFirst().map(ModuleAttribute::exports).map(
                exports -> exports.stream().map(ModuleExportInfo::exportedPackage)
                    .map(entry -> entry.name().stringValue()).collect(Collectors.toUnmodifiableSet())
            );
    }

    private static boolean described(ClassModel model) {
        String name = model.thisClass().asInternalName();
        String simple = name.substring(name.lastIndexOf('/') + 1);
        return MODULE_INFO.equals(simple) || PACKAGE_INFO.equals(simple);
    }

    private static String host(ClassModel model) {
        return model.findAttribute(Attributes.nestHost()).map(NestHostAttribute::nestHost)
            .map(ClassEntry::asInternalName).orElseGet(() -> model.thisClass().asInternalName());
    }

    private static ClassModel parse(Path file) {
        try {
            return ClassFile.of().parse(file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read compiled class " + file, exception);
        }
    }

    private static boolean text(Path file) {
        try {
            return Files.size(file) <= LARGEST_TEXT;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the size of " + file, exception);
        }
    }

    // Read as ISO-8859-1, which decodes every byte, so a file that is not UTF-8 text reads too. A class name is ASCII.
    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.ISO_8859_1);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + file, exception);
        }
    }

    private Stream<Path> javaSources() {
        return this.sources.stream().flatMap(root -> ModuleOutput.files(root, JAVA_SUFFIX).stream());
    }
}

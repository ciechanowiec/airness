package eu.ciechanowiec.airness.governance.bytecode;

import eu.ciechanowiec.airness.governance.ModuleOutput;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Every production class of a build, read from the output of all its modules at once, with every use one method
 * makes of another method or of a field.
 *
 * <p>The whole build is read together because a caller or a subclass in another module decides most of what the
 * structure rules ask, and no module on its own can tell whether a method's result is read or a class has a
 * subclass anywhere.
 */
final class ProjectClasses {

    private static final Set<String> DESCRIPTORS = Set.of("module-info", "package-info");

    private final Map<String, CompiledClass> classes;
    private final List<MethodUse> methodUses;
    private final List<CodeUses.FieldUse> fieldUses;
    private final Map<String, Set<String>> subclasses;

    private ProjectClasses(Collection<CompiledClass> classes) {
        this.classes = classes.stream().collect(Collectors.toUnmodifiableMap(CompiledClass::name, Function.identity()));
        this.methodUses = classes.stream().flatMap(CodeUses::methodUses).toList();
        this.fieldUses = classes.stream().flatMap(CodeUses::fieldUses).toList();
        this.subclasses = classes.stream()
            .flatMap(type -> type.supertypes().map(parent -> Map.entry(parent, type.name()))).collect(
                Collectors.groupingBy(
                    Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toUnmodifiableSet())
                )
            );
    }

    /**
     * Reads the compiled production classes of every module.
     *
     * @param modules the modules of the build
     * @return the classes and the uses among them
     */
    static ProjectClasses read(Collection<CompiledModule> modules) {
        return new ProjectClasses(
            modules.stream().flatMap(
                module -> Stream.concat(
                    ModuleOutput.files(module.classes(), ModuleOutput.CLASS_SUFFIX).stream()
                        .map(file -> new CompiledClass(parse(file), module, false)),
                    ModuleOutput.files(module.testClasses(), ModuleOutput.CLASS_SUFFIX).stream()
                        .map(file -> new CompiledClass(parse(file), module, true))
                )
            ).filter(type -> !DESCRIPTORS.contains(type.name().substring(type.name().lastIndexOf('/') + 1)))
                .collect(Collectors.toMap(CompiledClass::name, type -> type, ProjectClasses::production)).values()
        );
    }

    /**
     * The class of the build with the given name.
     *
     * @param name its internal name
     * @return the class, nothing when no module of the build compiled it
     */
    Optional<CompiledClass> find(String name) {
        return Optional.ofNullable(this.classes.get(name));
    }

    /**
     * Every class of the build.
     *
     * @return the classes
     */
    Stream<CompiledClass> all() {
        return this.classes.values().stream();
    }

    /**
     * Every production class of a module the check judges.
     *
     * @return the classes
     */
    Stream<CompiledClass> judged() {
        return this.all().filter(CompiledClass::judged);
    }

    /**
     * Every class, production or test, of a module the check judges.
     *
     * @return the classes
     */
    Stream<CompiledClass> judgedWithTests() {
        return this.all().filter(type -> type.module().judged());
    }

    /**
     * Every use a method of the build makes of a method.
     *
     * @return the uses
     */
    List<MethodUse> methodUses() {
        return this.methodUses;
    }

    /**
     * Every use a method of the build makes of a field.
     *
     * @return the uses
     */
    List<CodeUses.FieldUse> fieldUses() {
        return this.fieldUses;
    }

    /**
     * Every subtype of the given class among the classes of the build, direct or not.
     *
     * @param name the internal name of the class
     * @return the internal names of its subtypes
     */
    Set<String> subtypes(String name) {
        Set<String> found = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>(List.of(name));
        while (!pending.isEmpty()) {
            this.subclasses.getOrDefault(pending.pop(), Set.of()).stream().filter(found::add).forEach(pending::push);
        }
        return found;
    }

    /**
     * The declaration a use of a method reaches: the method of the named class, or the one it inherits from the
     * nearest class of the build above it.
     *
     * @param target the method as the use names it
     * @return the declaration, nothing when it is not a method of the build
     */
    Optional<MemberKey> declaration(MemberKey target) {
        return this.declaring(target, type -> type.method(target.name(), target.descriptor()).isPresent());
    }

    /**
     * The declaration a use of a field reaches, as {@link #declaration(MemberKey)} finds the one of a method.
     *
     * @param target the field as the use names it
     * @return the declaration, nothing when it is not a field of the build
     */
    Optional<MemberKey> fieldDeclaration(MemberKey target) {
        return this.declaring(target, type -> type.field(target.name(), target.descriptor()).isPresent());
    }

    private Optional<MemberKey> declaring(MemberKey target, Predicate<CompiledClass> declares) {
        Deque<String> pending = new ArrayDeque<>(List.of(target.owner()));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            Optional<CompiledClass> type = Optional.ofNullable(this.classes.get(pending.removeFirst()))
                .filter(found -> seen.add(found.name()));
            if (type.filter(declares).isPresent()) {
                return type.map(found -> target.in(found.name()));
            }
            type.stream().flatMap(CompiledClass::supertypes).forEach(pending::addLast);
        }
        return Optional.empty();
    }

    // A production class and a test class of one name, which a test that shadows a class of its module compiles,
    // leave the production one in the build.
    private static CompiledClass production(CompiledClass first, CompiledClass second) {
        return first.test() ? second : first;
    }

    private static ClassModel parse(Path file) {
        try {
            return ClassFile.of().parse(file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read compiled class " + file, exception);
        }
    }
}

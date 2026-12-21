package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.ClassModel;
import java.lang.reflect.AccessFlag;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The rules that judge a class by where the build uses it: a class only one other package uses, a package of
 * exceptions alone, and an abstract class nothing extends.
 *
 * <p>A class is judged with the classes nested in it, as one unit, as the unused-class check judges it. A class a
 * framework starts, as the unused-class check names its entry points, is passed over by the first rule, because what
 * places it is the framework's convention rather than its callers. A class no class of the build uses is left to the
 * unused-class check. A test class counts as a user and a subclass, so a class its own package's test uses stays
 * where it is.
 */
final class TypeRules {

    private final ProjectClasses project;
    private final Map<String, ClassNest> nests;
    private final Map<String, Set<String>> dependencies;
    private final Map<String, Set<String>> dependents;

    /**
     * Groups the classes of the build into nests and reads which nest uses which.
     *
     * @param project the classes of the build
     */
    TypeRules(ProjectClasses project) {
        this.project = project;
        this.nests = nests(project.all());
        Map<String, String> hosts = project.all()
            .collect(Collectors.toUnmodifiableMap(CompiledClass::name, CompiledClass::host));
        this.dependencies = this.nests.values().stream().collect(
            Collectors.toUnmodifiableMap(
                ClassNest::host, nest -> nest.references()
                    .flatMap(name -> Optional.ofNullable(hosts.get(name)).stream())
                    .filter(host -> !host.equals(nest.host())).collect(Collectors.toUnmodifiableSet())
            )
        );
        this.dependents = this.dependencies.entrySet().stream().flatMap(
            entry -> entry.getValue().stream().map(used -> Map.entry(used, entry.getKey()))
        ).collect(
            Collectors.groupingBy(
                Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toUnmodifiableSet())
            )
        );
    }

    /**
     * Every finding of the three rules over the judged classes.
     *
     * @return the findings
     */
    Stream<StructureFinding> findings() {
        return Stream.of(this.placement(), this.exceptionPackages(), this.abstractClasses()).flatMap(stream -> stream);
    }

    private Stream<StructureFinding> placement() {
        Set<String> started = this.started();
        List<Map.Entry<CompiledClass, String>> candidates = this.tops().filter(top -> !started.contains(top.name()))
            .flatMap(top -> this.onlyUser(top).map(other -> Map.entry(top, other)).stream()).toList();
        SourceWords words = SourceWords.under(
            candidates.isEmpty() ? List.of()
                : this.project.all().map(CompiledClass::module).distinct().flatMap(module -> module.sources().stream())
                    .toList()
        );
        return candidates.stream().filter(candidate -> this.agree(words, candidate.getKey(), candidate.getValue()))
            .map(
                candidate -> StructureFinding.of(
                    StructureRule.CLASS_PLACEMENT, candidate.getKey().name(),
                    candidate.getKey().name().replace('/', '.') + " is used only from "
                        + candidate.getValue().replace('/', '.')
                        + " and uses nothing of its own package, so it belongs there"
                )
            );
    }

    // The one other package of every class the nest uses and every class that uses it, when there is one.
    private Optional<String> onlyUser(CompiledClass top) {
        Set<String> users = this.dependents.getOrDefault(top.name(), Set.of());
        Set<String> used = this.dependencies.getOrDefault(top.name(), Set.of());
        Set<String> packages = Stream.concat(users.stream(), used.stream()).map(TypeRules::packageOf)
            .collect(Collectors.toUnmodifiableSet());
        return users.isEmpty() || packages.size() != 1 || packages.contains(top.packageName()) ? Optional.empty()
            : packages.stream().findFirst();
    }

    // Whether the sources agree with the class files: no source outside the other package writes the class's name,
    // and the class's own source writes the name of no other class of its package.
    private boolean agree(SourceWords words, CompiledClass top, String other) {
        String own = top.sourceFile().orElse("");
        Set<String> siblings = this.tops()
            .filter(sibling -> sibling.packageName().equals(top.packageName()) && !sibling.name().equals(top.name()))
            .flatMap(sibling -> sibling.simpleName().stream()).collect(Collectors.toUnmodifiableSet());
        return top.simpleName().map(simple -> words.naming(simple, top.packageName(), own)).orElse(Set.of()).stream()
            .allMatch(other::equals) && !words.writesAny(top.packageName(), own, siblings);
    }

    // The top-level classes of the judged modules that a framework, a launcher or a file of their module starts.
    private Set<String> started() {
        return this.project.judged().collect(Collectors.groupingBy(CompiledClass::module)).entrySet().stream()
            .flatMap(entry -> started(entry.getKey(), entry.getValue())).collect(Collectors.toUnmodifiableSet());
    }

    private static Stream<String> started(CompiledModule module, Collection<CompiledClass> classes) {
        Map<String, String> hosts = classes.stream()
            .collect(Collectors.toUnmodifiableMap(CompiledClass::name, CompiledClass::host));
        return new EntryPoints(nests(classes.stream()), hosts)
            .of(UnusedClassCheck.named(module.classes()), true, Optional.empty()).stream();
    }

    private Stream<StructureFinding> exceptionPackages() {
        return this.tops().collect(Collectors.groupingBy(CompiledClass::packageName)).entrySet().stream()
            .filter(entry -> entry.getValue().stream().allMatch(this::throwable)).map(
                entry -> new StructureFinding(
                    StructureRule.EXCEPTION_PACKAGE, entry.getValue().stream().map(CompiledClass::name).toList(),
                    Optional.empty(), "the package " + entry.getKey().replace('/', '.') + " holds only the exceptions "
                        + entry.getValue().stream().flatMap(top -> top.simpleName().stream()).sorted()
                            .collect(Collectors.joining(", "))
                )
            );
    }

    private boolean throwable(CompiledClass type) {
        Optional<String> parent = type.superclass();
        while (parent.isPresent()) {
            Optional<CompiledClass> own = parent.flatMap(this.project::find);
            if (own.isEmpty()) {
                return parent.map(TypeRules::platformThrowable).orElse(false);
            }
            parent = own.flatMap(CompiledClass::superclass);
        }
        return false;
    }

    private static boolean platformThrowable(String name) {
        try {
            return Throwable.class.isAssignableFrom(
                Class.forName(name.replace('/', '.'), false, ClassLoader.getPlatformClassLoader())
            );
        } catch (ClassNotFoundException | LinkageError _) {
            return false;
        }
    }

    private Stream<StructureFinding> abstractClasses() {
        return this.project.judged()
            .filter(type -> type.flag(AccessFlag.ABSTRACT) && !type.flag(AccessFlag.INTERFACE))
            .filter(type -> this.project.subtypes(type.name()).isEmpty()).map(
                type -> StructureFinding.of(
                    StructureRule.ABSTRACT_CLASS, type.name(),
                    type.name().replace('/', '.').replace('$', '.')
                        + " is abstract, yet no class of the build is a subclass of it"
                )
            );
    }

    private Stream<CompiledClass> tops() {
        return this.project.judged().filter(type -> type.name().equals(type.host()));
    }

    private static Map<String, ClassNest> nests(Stream<CompiledClass> classes) {
        return classes.collect(Collectors.groupingBy(CompiledClass::host)).entrySet().stream().collect(
            Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> new ClassNest(entry.getKey(), models(entry.getValue()))
            )
        );
    }

    private static List<ClassModel> models(Collection<CompiledClass> classes) {
        return classes.stream().map(CompiledClass::model).toList();
    }

    private static String packageOf(String name) {
        return name.substring(0, Math.max(0, name.lastIndexOf('/')));
    }
}

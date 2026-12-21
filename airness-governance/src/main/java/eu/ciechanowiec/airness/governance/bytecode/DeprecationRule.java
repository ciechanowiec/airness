package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.constantpool.ClassEntry;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * A class, method or field the build marks deprecated and still uses: the replacement the mark announces is
 * unfinished, and every new caller copies the use it should have replaced.
 *
 * <p>A use from deprecated code is passed over, because it goes when the deprecated code goes, and so is a use from
 * inside the deprecated class itself. Only production code counts, so a test that pins the deprecated behavior until
 * it is removed is no finding.
 */
final class DeprecationRule {

    private static final int NAMED = 3;

    private final ProjectClasses project;

    /**
     * Reads the given build.
     *
     * @param project the classes of the build
     */
    DeprecationRule(ProjectClasses project) {
        this.project = project;
    }

    /**
     * Every deprecated class, method and field of the judged classes that the build still uses.
     *
     * @return the findings
     */
    Stream<StructureFinding> findings() {
        return this.project.judged().flatMap(
            type -> Stream.of(this.ofClass(type), this.ofMethods(type), this.ofFields(type)).flatMap(stream -> stream)
        );
    }

    private Stream<StructureFinding> ofClass(CompiledClass type) {
        if (!CompiledClass.deprecated(type.model())) {
            return Stream.empty();
        }
        List<String> users = this.project.all().filter(other -> this.counts(other, type.name()))
            .filter(other -> names(other, type.name())).map(CompiledClass::name).toList();
        return finding(type.name(), Optional.empty(), users);
    }

    private Stream<StructureFinding> ofMethods(CompiledClass type) {
        return type.methods().stream().filter(CompiledClass::deprecated).map(type::key).flatMap(
            key -> finding(
                key.owner(), Optional.of(key), this.users(
                    this.project.methodUses().stream().filter(
                        use -> this.project.declaration(use.target()).filter(key::equals).isPresent()
                    ).map(MethodUse::from), type
                )
            )
        );
    }

    private Stream<StructureFinding> ofFields(CompiledClass type) {
        return type.model().fields().stream().filter(CompiledClass::deprecated).map(type::key).flatMap(
            key -> finding(
                key.owner(), Optional.of(key), this.users(
                    this.project.fieldUses().stream().filter(
                        use -> this.project.fieldDeclaration(use.target()).filter(key::equals).isPresent()
                    ).map(CodeUses.FieldUse::from), type
                )
            )
        );
    }

    // The classes of the methods that use a member, leaving out the deprecated ones and the member's own class.
    private List<String> users(Stream<MemberKey> from, CompiledClass type) {
        return from.filter(
            method -> this.project.find(method.owner()).filter(user -> this.counts(user, type.name())).isPresent()
        ).filter(method -> !this.deprecated(method)).map(MemberKey::owner).distinct().sorted().toList();
    }

    // Whether a use from the class counts: a production class outside the deprecated one and outside deprecated
    // code.
    private boolean counts(CompiledClass user, String deprecated) {
        return !user.test() && !this.inside(user.name(), deprecated) && !this.deprecatedCode(user.name());
    }

    private boolean deprecated(MemberKey method) {
        return this.project.find(method.owner()).flatMap(user -> user.method(method.name(), method.descriptor()))
            .map(CompiledClass::deprecated).orElse(false);
    }

    private static Stream<StructureFinding> finding(String holder, Optional<MemberKey> member, List<String> users) {
        String subject = member.map(MemberKey::readable).orElseGet(() -> holder.replace('/', '.').replace('$', '.'));
        String named = users.stream().limit(NAMED).map(user -> user.replace('/', '.').replace('$', '.'))
            .collect(Collectors.joining(", "));
        String more = users.size() > NAMED ? " and " + (users.size() - NAMED) + " more" : "";
        return users.isEmpty() ? Stream.empty() : Stream.of(
            new StructureFinding(
                StructureRule.DEPRECATED_USE, List.of(holder), member,
                subject + " is deprecated, yet " + named + more + " still use(s) it"
            )
        );
    }

    // Whether the class is the given one or declared inside it.
    private boolean inside(String member, String container) {
        return Stream.iterate(Optional.of(member), Optional::isPresent, this::outer).flatMap(Optional::stream)
            .anyMatch(container::equals);
    }

    // Whether the class, or a class around it, is deprecated.
    private boolean deprecatedCode(String name) {
        return Stream.iterate(Optional.of(name), Optional::isPresent, this::outer).flatMap(Optional::stream)
            .flatMap(current -> this.project.find(current).stream())
            .anyMatch(type -> CompiledClass.deprecated(type.model()));
    }

    // The class around the given one.
    private Optional<String> outer(Optional<String> name) {
        return name.flatMap(this.project::find).flatMap(CompiledClass::enclosing);
    }

    private static boolean names(CompiledClass user, String name) {
        return StreamSupport.stream(user.model().constantPool().spliterator(), false)
            .anyMatch(entry -> entry instanceof ClassEntry type && type.asInternalName().equals(name));
    }
}

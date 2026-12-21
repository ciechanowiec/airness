package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.reflect.AccessFlag;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * A top-level class with every class nested in it, which the compiler writes to files of their own: the unit a
 * reader of source code sees as one class, and the unit the unused-class check judges.
 *
 * @param host    the internal name of the top-level class, such as {@code com/example/Tasks}
 * @param members the compiled classes of the nest, the top-level one among them
 */
record ClassNest(String host, List<ClassModel> members) {

    private static final Set<String> MAIN_DESCRIPTORS = Set.of("([Ljava/lang/String;)V", "()V");
    // A name as a class file or a text spells it: slashed, as a descriptor or a signature holds it, or dotted, as a
    // resource or a string handed to Class.forName holds it.
    private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*(?:[/.][A-Za-z_$][\\w$]*)+");

    ClassNest {
        members = List.copyOf(members);
    }

    /**
     * The candidate class names a text holds, in internal form, each also without the {@code L} a descriptor opens
     * it with. Most name no class of the module, and the caller keeps those that do.
     *
     * @param text a constant of a class file, or a resource
     * @return the candidates
     */
    static Stream<String> names(CharSequence text) {
        return NAME.matcher(text).results().map(match -> match.group().replace('.', '/'))
            .flatMap(name -> name.startsWith("L") ? Stream.of(name, name.substring(1)) : Stream.of(name));
    }

    /**
     * Every class name any member of the nest refers to: the classes its constant pools name, and every name its
     * strings, descriptors and signatures spell, such as a generic type argument, a class an annotation names as a
     * value, or a name handed to {@link Class#forName(String)}.
     *
     * @return the candidates, the nest's own among them
     */
    Stream<String> references() {
        return this.members.stream().flatMap(
            member -> StreamSupport.stream(member.constantPool().spliterator(), false).flatMap(ClassNest::named)
        );
    }

    /**
     * The internal names of the annotations any member of the nest, or any method or field of one, carries, whether
     * the runtime sees them or the class file alone keeps them.
     *
     * @return the annotation types
     */
    Stream<String> annotations() {
        return this.members.stream().flatMap(
            member -> Stream.of(
                annotationTypes(
                    member.findAttribute(Attributes.runtimeVisibleAnnotations())
                        .map(RuntimeVisibleAnnotationsAttribute::annotations).orElse(List.of())
                ),
                annotationTypes(
                    member.findAttribute(Attributes.runtimeInvisibleAnnotations())
                        .map(RuntimeInvisibleAnnotationsAttribute::annotations).orElse(List.of())
                ),
                member.methods().stream().flatMap(ClassNest::memberAnnotations),
                member.fields().stream().flatMap(ClassNest::memberAnnotations)
            ).flatMap(stream -> stream)
        );
    }

    /**
     * The types the top-level class extends or implements directly.
     *
     * @return their internal names
     */
    Stream<String> supertypes() {
        ClassModel top = this.top();
        return Stream.concat(top.superclass().stream(), top.interfaces().stream()).map(ClassEntry::asInternalName);
    }

    /**
     * Whether a member of the nest declares a method a launcher starts: a {@code main} that takes the arguments or,
     * as Java 25 allows, nothing.
     *
     * @return whether the nest launches
     */
    boolean launches() {
        return this.members.stream().flatMap(member -> member.methods().stream()).anyMatch(
            method -> "main".equals(method.methodName().stringValue())
                && MAIN_DESCRIPTORS.contains(method.methodType().stringValue())
        );
    }

    /**
     * Whether a use of the nest may leave no trace in the class file that uses it: the compiler copies a constant
     * into its user, and the user of an annotation the class file does not keep names it nowhere.
     *
     * @return whether a compiled use of the nest may be invisible
     */
    boolean inlinable() {
        return this.flag(AccessFlag.ANNOTATION) || this.members.stream().flatMap(member -> member.fields().stream())
            .anyMatch(field -> field.findAttribute(Attributes.constantValue()).isPresent());
    }

    /**
     * Whether the top-level class has the given access flag.
     *
     * @param flag the flag
     * @return whether it has it
     */
    boolean flag(AccessFlag flag) {
        return this.top().flags().has(flag);
    }

    /**
     * The name of the top-level class as source code writes it.
     *
     * @return such as {@code com.example.Tasks}
     */
    String binaryName() {
        return this.host.replace('/', '.');
    }

    /**
     * The simple name of the top-level class.
     *
     * @return such as {@code Tasks}
     */
    String simpleName() {
        return this.host.substring(this.host.lastIndexOf('/') + 1);
    }

    /**
     * The package of the top-level class, in internal form.
     *
     * @return such as {@code com/example}, empty in the unnamed package
     */
    String packageName() {
        return this.host.substring(0, Math.max(0, this.host.lastIndexOf('/')));
    }

    private ClassModel top() {
        return this.members.stream().filter(member -> this.host.equals(member.thisClass().asInternalName()))
            .findFirst().orElseThrow(() -> new IllegalStateException("The nest " + this.host + " has no host"));
    }

    private static Stream<String> named(PoolEntry entry) {
        return switch (entry) {
            case ClassEntry type -> names(type.asInternalName());
            case Utf8Entry text -> names(text.stringValue());
            default -> Stream.empty();
        };
    }

    private static Stream<String> memberAnnotations(FieldModel field) {
        return Stream.concat(
            annotationTypes(
                field.findAttribute(Attributes.runtimeVisibleAnnotations())
                    .map(RuntimeVisibleAnnotationsAttribute::annotations).orElse(List.of())
            ),
            annotationTypes(
                field.findAttribute(Attributes.runtimeInvisibleAnnotations())
                    .map(RuntimeInvisibleAnnotationsAttribute::annotations).orElse(List.of())
            )
        );
    }

    private static Stream<String> memberAnnotations(MethodModel method) {
        return Stream.concat(
            annotationTypes(
                method.findAttribute(Attributes.runtimeVisibleAnnotations())
                    .map(RuntimeVisibleAnnotationsAttribute::annotations).orElse(List.of())
            ),
            annotationTypes(
                method.findAttribute(Attributes.runtimeInvisibleAnnotations())
                    .map(RuntimeInvisibleAnnotationsAttribute::annotations).orElse(List.of())
            )
        );
    }

    private static Stream<String> annotationTypes(List<Annotation> annotations) {
        return annotations.stream().map(annotation -> annotation.classSymbol().descriptorString())
            .map(descriptor -> descriptor.substring(1, descriptor.length() - 1));
    }
}

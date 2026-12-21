package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.EnclosingMethodAttribute;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.NestHostAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.reflect.AccessFlag;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One compiled class of the build, with the module it was compiled in.
 *
 * @param model  the class file
 * @param module the module whose output holds it
 * @param test   whether it is a test class, which the check reads as a caller and never judges
 */
record CompiledClass(ClassModel model, CompiledModule module, boolean test) {

    private static final String DEPRECATED = "Ljava/lang/Deprecated;";

    /**
     * Whether the check judges the class: a production class of a judged module.
     *
     * @return whether it does
     */
    boolean judged() {
        return this.module.judged() && !this.test;
    }

    /**
     * The internal name of the class.
     *
     * @return such as {@code com/example/Tasks$Runner}
     */
    String name() {
        return this.model.thisClass().asInternalName();
    }

    /**
     * The top-level class of the nest the class belongs to.
     *
     * @return its internal name, the class's own for a top-level class
     */
    String host() {
        return this.model.findAttribute(Attributes.nestHost()).map(NestHostAttribute::nestHost)
            .map(ClassEntry::asInternalName).orElseGet(this::name);
    }

    /**
     * The package of the class, in internal form.
     *
     * @return such as {@code com/example}, empty in the unnamed package
     */
    String packageName() {
        String name = this.name();
        return name.substring(0, Math.max(0, name.lastIndexOf('/')));
    }

    /**
     * The class this one is declared in: the class around a member class, or the class whose code declares a local
     * or anonymous one.
     *
     * @return its internal name, nothing for a top-level class
     */
    Optional<String> enclosing() {
        String name = this.name();
        Optional<String> outer = this.model.findAttribute(Attributes.innerClasses()).stream()
            .map(InnerClassesAttribute::classes).flatMap(List::stream)
            .filter(info -> info.innerClass().asInternalName().equals(name))
            .flatMap(info -> info.outerClass().stream()).map(ClassEntry::asInternalName).findFirst();
        return outer.or(
            () -> this.model.findAttribute(Attributes.enclosingMethod())
                .map(EnclosingMethodAttribute::enclosingClass).map(ClassEntry::asInternalName)
        );
    }

    /**
     * The simple name the source gives the class, when it gives one.
     *
     * @return such as {@code Runner}, nothing for an anonymous class
     */
    Optional<String> simpleName() {
        String name = this.name();
        Optional<InnerClassInfo> nested = this.model.findAttribute(Attributes.innerClasses()).stream()
            .flatMap(attribute -> attribute.classes().stream())
            .filter(info -> info.innerClass().asInternalName().equals(name)).findFirst();
        return nested.isPresent() ? nested.flatMap(InnerClassInfo::innerName).map(Utf8Entry::stringValue)
            : Optional.of(name.substring(name.lastIndexOf('/') + 1));
    }

    /**
     * The name of the source file the class was compiled from.
     *
     * @return such as {@code Tasks.java}
     */
    Optional<String> sourceFile() {
        return this.model.findAttribute(Attributes.sourceFile()).map(SourceFileAttribute::sourceFile)
            .map(Utf8Entry::stringValue);
    }

    /**
     * Its superclass.
     *
     * @return its internal name, nothing for {@link Object} and a module descriptor
     */
    Optional<String> superclass() {
        return this.model.superclass().map(ClassEntry::asInternalName);
    }

    /**
     * Its superclass and the interfaces it implements directly.
     *
     * @return their internal names
     */
    Stream<String> supertypes() {
        return Stream.concat(
            this.superclass().stream(), this.model.interfaces().stream().map(ClassEntry::asInternalName)
        );
    }

    /**
     * The methods the class declares.
     *
     * @return the methods
     */
    List<MethodModel> methods() {
        return this.model.methods();
    }

    /**
     * The method with the given name and descriptor, when the class declares one.
     *
     * @param name       the name
     * @param descriptor the descriptor
     * @return the method
     */
    Optional<MethodModel> method(String name, String descriptor) {
        return this.methods().stream().filter(
            method -> method.methodName().equalsString(name) && method.methodType().equalsString(descriptor)
        ).findFirst();
    }

    /**
     * The field with the given name and descriptor, when the class declares one.
     *
     * @param name       the name
     * @param descriptor the descriptor
     * @return the field
     */
    Optional<FieldModel> field(String name, String descriptor) {
        return this.model.fields().stream().filter(
            field -> field.fieldName().equalsString(name) && field.fieldType().equalsString(descriptor)
        ).findFirst();
    }

    /**
     * Whether the class has the given access flag.
     *
     * @param flag the flag
     * @return whether it has it
     */
    boolean flag(AccessFlag flag) {
        return this.model.flags().has(flag);
    }

    /**
     * Whether a class, a method or a field is deprecated.
     *
     * @param element the class, method or field
     * @return whether its source marks it {@link Deprecated}
     */
    static boolean deprecated(AttributedElement element) {
        return element.findAttribute(Attributes.runtimeVisibleAnnotations())
            .map(RuntimeVisibleAnnotationsAttribute::annotations).orElse(List.of()).stream()
            .anyMatch(annotation -> annotation.className().equalsString(DEPRECATED));
    }

    /**
     * The key of a method of the class.
     *
     * @param method the method
     * @return its key
     */
    MemberKey key(MethodModel method) {
        return new MemberKey(this.name(), method.methodName().stringValue(), method.methodType().stringValue());
    }

    /**
     * The key of a field of the class.
     *
     * @param field the field
     * @return its key
     */
    MemberKey key(FieldModel field) {
        return new MemberKey(this.name(), field.fieldName().stringValue(), field.fieldType().stringValue());
    }

    /**
     * Whether the method is one the compiler wrote rather than the source: a bridge, a lambda body or an accessor.
     *
     * @param method the method
     * @return whether it is synthetic
     */
    static boolean synthetic(MethodModel method) {
        return method.flags().has(AccessFlag.SYNTHETIC);
    }
}

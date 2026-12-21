package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.constant.MethodTypeDesc;

/**
 * A method or a field as a class file names it: the class that declares it or that a use names, its name and its
 * descriptor.
 *
 * @param owner      the internal name of the class, such as {@code com/example/Tasks}
 * @param name       the member's name
 * @param descriptor the member's descriptor, such as {@code (II)I}
 */
record MemberKey(String owner, String name, String descriptor) {

    /**
     * The same member as named by another class, as a use through a subtype names an inherited method.
     *
     * @param other the internal name of the other class
     * @return the member under that class
     */
    MemberKey in(String other) {
        return new MemberKey(other, this.name, this.descriptor);
    }

    /**
     * How many parameters the method declares.
     *
     * @return the count
     */
    int parameters() {
        return MethodTypeDesc.ofDescriptor(this.descriptor).parameterCount();
    }

    /**
     * Whether the method returns a value.
     *
     * @return whether its return type is other than {@code void}
     */
    boolean returnsValue() {
        return !this.descriptor.endsWith(")V");
    }

    /**
     * The member as a reader of source code names it.
     *
     * @return such as {@code com.example.Tasks.next}
     */
    String readable() {
        return this.owner.replace('/', '.').replace('$', '.') + '.' + this.name;
    }
}

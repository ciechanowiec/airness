package eu.ciechanowiec.airness.governance.bytecode;

import java.util.List;
import java.util.Optional;

/**
 * One place a method of the build is named from a method of the build: a call, or a method handle such as a method
 * reference compiles to.
 *
 * @param from      the method the use is in, owned by the class it is compiled into
 * @param target    the method as the use names it, owned by the class the use names
 * @param handle    whether the use is a method handle, whose result and arguments the code that holds it decides
 * @param discarded whether the call drops what the method returns right after it returns it
 * @param arguments for each parameter, the constant the call passes, or nothing when it passes another value or the
 *                  value cannot be read
 */
record MethodUse(
    MemberKey from, MemberKey target, boolean handle, boolean discarded,
    List<Optional<String>> arguments
) {

    MethodUse {
        arguments = List.copyOf(arguments);
    }

    /**
     * The internal name of the class the use is compiled into.
     *
     * @return such as {@code com/example/Tasks$Runner}
     */
    String caller() {
        return this.from.owner();
    }
}

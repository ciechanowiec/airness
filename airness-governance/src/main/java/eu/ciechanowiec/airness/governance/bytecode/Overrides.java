package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.MethodModel;
import java.lang.reflect.AccessFlag;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which methods of the build stand alone: no class above declares them and no class of the build below redeclares
 * them, so their callers are every caller of the method there is.
 *
 * <p>A class above that the build does not compile is read from the platform when it is a class of the JDK. Any
 * other one is a library the check cannot see into, so a method of a class below it that a subclass could inherit is
 * taken to override something there, and passed over.
 */
final class Overrides {

    private static final String CONSTRUCTOR = "<init>";
    private static final String INITIALIZER = "<clinit>";

    private final ProjectClasses project;
    private final Map<String, Optional<Set<String>>> platform;

    /**
     * Reads the hierarchy of the given build.
     *
     * @param project the classes of the build
     */
    Overrides(ProjectClasses project) {
        this.project = project;
        this.platform = new HashMap<>();
    }

    /**
     * Whether the method stands alone: an ordinary method of the source, not inherited from above and not redeclared
     * below.
     *
     * @param type   the class that declares it
     * @param method the method
     * @return whether it does
     */
    boolean alone(CompiledClass type, MethodModel method) {
        boolean written = !CompiledClass.synthetic(method) && !special(method);
        boolean single = fixed(method) || this.unrelated(type, method);
        return written && single;
    }

    /**
     * Whether the method could not take part in overriding at all: a private or a static method.
     *
     * @param method the method
     * @return whether it could not
     */
    static boolean fixed(MethodModel method) {
        return method.flags().has(AccessFlag.PRIVATE) || method.flags().has(AccessFlag.STATIC);
    }

    /**
     * Whether the method is a constructor or a static initializer.
     *
     * @param method the method
     * @return whether it is
     */
    static boolean special(MethodModel method) {
        String name = method.methodName().stringValue();
        return CONSTRUCTOR.equals(name) || INITIALIZER.equals(name);
    }

    // Whether no class above declares the method and no class of the build below redeclares it.
    private boolean unrelated(CompiledClass type, MethodModel method) {
        return !this.overrides(type, method) && !this.overridden(type, method);
    }

    private boolean overrides(CompiledClass type, MethodModel method) {
        String name = method.methodName().stringValue();
        int arity = type.key(method).parameters();
        boolean bridged = type.methods().stream().anyMatch(
            other -> other.flags().has(AccessFlag.BRIDGE) && other.methodName().equalsString(name)
        );
        String descriptor = method.methodType().stringValue();
        return bridged || this.above(type).anyMatch(
            parent -> this.project.find(parent).map(found -> found.method(name, descriptor).isPresent())
                .orElseGet(() -> this.platform(parent).map(names -> names.contains(name + '/' + arity)).orElse(true))
        );
    }

    private boolean overridden(CompiledClass type, MethodModel method) {
        return this.project.subtypes(type.name()).stream().flatMap(sub -> this.project.find(sub).stream()).anyMatch(
            sub -> sub.method(method.methodName().stringValue(), method.methodType().stringValue()).isPresent()
        );
    }

    // Every class and interface above the given one, the ones outside the build included but not climbed.
    private Stream<String> above(CompiledClass type) {
        Set<String> seen = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>(type.supertypes().toList());
        while (!pending.isEmpty()) {
            String next = pending.pop();
            if (seen.add(next)) {
                this.project.find(next).stream().flatMap(CompiledClass::supertypes).forEach(pending::push);
            }
        }
        return seen.stream();
    }

    // The name and parameter count of every method a class of the platform and the classes above it declare that a
    // subclass could override, or nothing when the class is not one of the platform.
    private Optional<Set<String>> platform(String name) {
        return this.platform.computeIfAbsent(name, Overrides::inheritable);
    }

    private static Optional<Set<String>> inheritable(String name) {
        try {
            Class<?> type = Class.forName(name.replace('/', '.'), false, ClassLoader.getPlatformClassLoader());
            return Optional.of(
                Stream.iterate(List.<Class<?>>of(type), level -> !level.isEmpty(), Overrides::parents)
                    .flatMap(List::stream).flatMap(parent -> Stream.of(parent.getDeclaredMethods()))
                    .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                    .filter(method -> !Modifier.isStatic(method.getModifiers()))
                    .map(method -> method.getName() + '/' + method.getParameterCount())
                    .collect(Collectors.toUnmodifiableSet())
            );
        } catch (ClassNotFoundException | LinkageError _) {
            return Optional.empty();
        }
    }

    private static List<Class<?>> parents(List<Class<?>> level) {
        return level.stream().flatMap(
            type -> Stream.concat(Stream.ofNullable(type.getSuperclass()), Stream.of(type.getInterfaces()))
        ).toList();
    }
}

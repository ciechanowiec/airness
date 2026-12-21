package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.reflect.AccessFlag;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The classes of a module that production runs of its own accord, from which every class it needs is reached.
 *
 * <p>A class is an entry point when a launcher starts it through a {@code main}, when a framework finds it by an
 * annotation or by the interface it extends, when a file of the module names it, or when it is part of the declared
 * public interface of a library. The rules are written to keep a class rather than to report one: a framework's
 * annotation is any annotation outside the platform and the plain marker libraries, and a custom stereotype counts
 * as the annotations it carries.
 *
 * <ul>
 * <li>A {@code main} that takes the arguments or, as Java 25 allows, nothing.</li>
 * <li>An annotation of a framework on the class, a method or a field, as {@code @Component}, {@code @Entity},
 * {@code @Bean} or {@code @Mojo}, whether the runtime sees it or the class file alone keeps it, or an annotation
 * of the module that carries one.</li>
 * <li>An interface built on an interface of a framework, as a Spring Data repository is.</li>
 * <li>A name in a file of the module beside its classes, as {@code META-INF/services}, {@code spring.factories},
 * an {@code .imports} file, a plugin descriptor or a template that names a class.</li>
 * <li>In a library, every public top-level class, or with a module descriptor every one in an exported package.
 * An application, such as a Spring Boot one, declares no public interface.</li>
 * </ul>
 */
final class EntryPoints {

    // The packages of the platform and of the libraries whose annotations mark nothing a framework starts.
    private static final List<String> INERT = List.of(
        "java/", "jdk/", "sun/", "javax/annotation/processing/", "org/jspecify/", "lombok/", "edu/umd/cs/findbugs/",
        "com/google/errorprone/annotations/", "org/jetbrains/annotations/", "org/apiguardian/",
        "eu/ciechanowiec/airness/Justification"
    );
    // The packages whose interfaces a framework never implements on a module's behalf.
    private static final List<String> PLATFORM = List.of("java/", "jdk/", "javax/", "sun/");

    private final Map<String, ClassNest> nests;
    private final Map<String, String> hosts;

    /**
     * Reads the entry points among the given nests.
     *
     * @param nests the module's classes, by the internal name of each nest's top-level class
     * @param hosts the top-level class of every class of the module, by its internal name
     */
    EntryPoints(Map<String, ClassNest> nests, Map<String, String> hosts) {
        this.nests = Map.copyOf(nests);
        this.hosts = Map.copyOf(hosts);
    }

    /**
     * The nests production starts of its own accord.
     *
     * @param named       the candidate class names the module's other files hold
     * @param application whether the module is an application, which declares no public interface
     * @param exported    the packages a module descriptor exports, when the module has one
     * @return the internal names of the entry points' top-level classes
     */
    Set<String> of(Stream<String> named, boolean application, Optional<Set<String>> exported) {
        Predicate<ClassNest> published = nest -> !application && nest.flag(AccessFlag.PUBLIC)
            && exported.map(packages -> packages.contains(nest.packageName())).orElse(true);
        Stream<String> declared = this.nests.values().stream().filter(
            nest -> nest.launches() || this.marked(nest, new HashSet<>()) || this.repository(nest)
                || published.test(nest)
        ).map(ClassNest::host);
        return Stream.concat(declared, named.flatMap(name -> Optional.ofNullable(this.hosts.get(name)).stream()))
            .collect(Collectors.toUnmodifiableSet());
    }

    // Whether a framework's annotation marks the nest, directly or through an annotation of the module. The visited
    // nests end an annotation that, through others, carries itself.
    private boolean marked(ClassNest nest, Set<String> visited) {
        visited.add(nest.host());
        return nest.annotations().anyMatch(annotation -> this.framework(annotation, visited));
    }

    private boolean framework(String annotation, Set<String> visited) {
        Optional<ClassNest> own = Optional.ofNullable(this.hosts.get(annotation)).map(this.nests::get);
        return own.map(nest -> !visited.contains(nest.host()) && this.marked(nest, visited))
            .orElseGet(() -> INERT.stream().noneMatch(annotation::startsWith));
    }

    // Whether the nest is an interface a framework implements because of what it extends.
    private boolean repository(ClassNest nest) {
        return nest.flag(AccessFlag.INTERFACE) && nest.supertypes().anyMatch(
            type -> !this.hosts.containsKey(type) && PLATFORM.stream().noneMatch(type::startsWith)
        );
    }
}

package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.VisitorState;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * What the checks of this package ask about a member: whether a tool wrote it and whether it is one of the
 * methods that order two values.
 */
@UtilityClass
final class Members {

    private static final String COMPARATOR = "java.util.Comparator";

    /**
     * Whether the compiler or Lombok wrote the member rather than its author.
     *
     * @param symbol the member
     * @param state  the visitor state that resolves the annotation
     * @return whether the member is generated
     */
    static boolean generated(Symbol symbol, VisitorState state) {
        long generated = Flags.GENERATED_MEMBER | Flags.GENERATEDCONSTR;
        return (symbol.flags() & generated) != 0 || ASTHelpers.hasAnnotation(symbol, "lombok.Generated", state);
    }

    /**
     * Whether a method implements {@code Comparator.compare}.
     *
     * @param method the method
     * @param state  the visitor state that supplies the types
     * @return whether it is a comparator's comparison
     */
    static boolean comparesTwo(Symbol.MethodSymbol method, VisitorState state) {
        return overrides(method, COMPARATOR, "compare", state);
    }

    /**
     * Whether a method implements {@link Comparable#compareTo}.
     *
     * @param method the method
     * @param state  the visitor state that supplies the types
     * @return whether it is the natural ordering of its class
     */
    static boolean comparesToAnother(Symbol.MethodSymbol method, VisitorState state) {
        return overrides(method, "java.lang.Comparable", "compareTo", state);
    }

    /**
     * Whether a lambda or another functional expression is a {@code Comparator}.
     *
     * @param expression the expression
     * @return whether its type is a comparator
     */
    static boolean isComparator(Tree expression) {
        return Optional.ofNullable(ASTHelpers.getType(expression))
            .map(Type::asElement)
            .filter(element -> element.getQualifiedName().contentEquals(COMPARATOR))
            .isPresent();
    }

    private static boolean overrides(Symbol.MethodSymbol method, String owner, String name, VisitorState state) {
        return method.getSimpleName().contentEquals(name) && ASTHelpers.findSuperMethods(method, state.getTypes())
            .stream()
            .anyMatch(overridden -> overridden.owner.getQualifiedName().contentEquals(owner));
    }
}

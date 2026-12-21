package eu.ciechanowiec.airness.errorprone.exceptions;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.TryTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnionTypeTree;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.TypeTag;
import eu.ciechanowiec.airness.errorprone.KnownTypes;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Names the checked exceptions a catch clause or a throws clause stands for rather than a supertype of them.
 *
 * <p>A catch clause for a checked type of which the try block throws only proper subtypes reads as handling
 * failures the block cannot raise, and it silently takes in every further subtype a later change lets the
 * block throw. A throws clause naming such a supertype makes every caller handle more than the method can
 * raise. The thrown exceptions are those the compiler itself counts: the declared exceptions of the methods
 * and constructors called, the closing of resources and the {@code throw} statements, less what a nested
 * try catches, with lambdas and nested classes left out.
 *
 * <p>In a catch clause {@link Exception} and {@link Throwable} are left alone, since they also catch the
 * unchecked exceptions any code can raise. A throws clause is judged on a method no override can replace,
 * unless an overridden method declares the same type, and not on a constructor or a JUnit method, whose
 * declared exceptions the test rules govern. A checked type the code never throws at all, and a type another
 * entry of the same throws clause covers or is covered by, are the concern of the compiler's checks for
 * exceptions declared but not thrown and for redundant throws entries.
 */
@BugPattern(
    summary = "Name the checked exceptions the code throws rather than a supertype of them",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessCheckedExceptionIsPrecise extends BugChecker implements TryTreeMatcher, MethodTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Description matchTry(TryTree statement, VisitorState state) {
        List<Type> reaching = new ArrayList<>(reaching(statement, state));
        for (CatchTree handler : statement.getCatches()) {
            List<? extends Tree> alternatives = alternatives(handler.getParameter().getType());
            alternatives.stream()
                .filter(alternative -> catchable(ASTHelpers.getType(alternative), state))
                .forEach(
                    alternative -> narrower(ASTHelpers.getType(alternative), reaching, state).ifPresent(
                        names -> state.reportMatch(
                            this.message(
                                alternative, "Catch what the try block throws, " + names
                                    + ", rather than its supertype "
                                    + simpleName(ASTHelpers.getType(alternative))
                            )
                        )
                    )
                );
            reaching.removeIf(
                thrown -> alternatives.stream().anyMatch(
                    alternative -> ASTHelpers.isSubtype(thrown, ASTHelpers.getType(alternative), state)
                )
            );
        }
        return Description.NO_MATCH;
    }

    @Override
    public Description matchMethod(MethodTree method, VisitorState state) {
        Symbol.MethodSymbol symbol = ASTHelpers.getSymbol(method);
        List<Type> thrown = Optional.ofNullable(method.getBody())
            .filter(_ -> judged(method, symbol))
            .map(body -> checked(thrownBy(body, state), state))
            .filter(AirnessCheckedExceptionIsPrecise::allClasses)
            .orElse(List.of());
        List<Type> inherited = ASTHelpers.findSuperMethods(symbol, state.getTypes()).stream()
            .flatMap(overridden -> overridden.getThrownTypes().stream())
            .toList();
        List<Type> declaredTypes = method.getThrows().stream().map(ASTHelpers::getType).toList();
        method.getThrows().stream()
            .filter(declared -> own(ASTHelpers.getType(declared), inherited, state))
            .filter(declared -> alone(ASTHelpers.getType(declared), declaredTypes, state))
            .forEach(
                declared -> narrower(ASTHelpers.getType(declared), thrown, state).ifPresent(
                    names -> state.reportMatch(
                        this.message(
                            declared, "Declare what the method throws, " + names + ", rather than its supertype "
                                + simpleName(ASTHelpers.getType(declared))
                        )
                    )
                )
            );
        return Description.NO_MATCH;
    }

    private static List<Type> reaching(TryTree statement, VisitorState state) {
        return Optional.of(statement)
            .filter(guarded -> !guarded.getCatches().isEmpty())
            .map(guarded -> checked(guardedBy(guarded, state), state))
            .filter(AirnessCheckedExceptionIsPrecise::allClasses)
            .orElse(List.of());
    }

    private static boolean judged(MethodTree method, Symbol.MethodSymbol symbol) {
        boolean exempt = method.getThrows().isEmpty() || symbol.isConstructor()
            || ASTHelpers.methodCanBeOverridden(symbol) || testFramework(symbol);
        return !exempt;
    }

    /**
     * Whether no other type of the same throws clause is a subtype or a supertype of a declared one, a relation
     * the compiler's check for redundant throws entries already answers.
     */
    private static boolean alone(Type declared, List<Type> declaredTypes, VisitorState state) {
        return declaredTypes.stream()
            .filter(other -> !ASTHelpers.isSameType(other, declared, state))
            .noneMatch(
                other -> ASTHelpers.isSubtype(other, declared, state) || ASTHelpers.isSubtype(declared, other, state)
            );
    }

    private static boolean own(@Nullable Type declared, List<Type> inherited, VisitorState state) {
        return Optional.ofNullable(declared)
            .filter(type -> type.hasTag(TypeTag.CLASS) && ASTHelpers.isCheckedExceptionType(type, state))
            .filter(type -> inherited.stream().noneMatch(overridden -> ASTHelpers.isSameType(overridden, type, state)))
            .isPresent();
    }

    /**
     * The names of the thrown types a declared type stands for, when each of them is a proper subtype of it.
     *
     * @param declared the type a clause names
     * @param thrown   the checked types the code throws
     * @param state    the visitor state
     * @return the sorted simple names, or nothing when the declared type is needed as it is or not at all
     */
    private static Optional<String> narrower(Type declared, Collection<Type> thrown, VisitorState state) {
        boolean needed = thrown.stream().anyMatch(type -> ASTHelpers.isSubtype(declared, type, state));
        List<Type> covered = thrown.stream().filter(type -> ASTHelpers.isSubtype(type, declared, state)).toList();
        return needed || covered.isEmpty()
            ? Optional.empty()
            : Optional.of(
                covered.stream().map(AirnessCheckedExceptionIsPrecise::simpleName).sorted().distinct()
                    .collect(Collectors.joining(", "))
            );
    }

    private static boolean catchable(Type caught, VisitorState state) {
        return ASTHelpers.isCheckedExceptionType(caught, state)
            && !ASTHelpers.isSameType(caught, state.getSymtab().exceptionType, state)
            && !ASTHelpers.isSameType(caught, state.getSymtab().throwableType, state);
    }

    private static Set<Type> guardedBy(TryTree statement, VisitorState state) {
        ASTHelpers.ScanThrownTypes scanner = new ASTHelpers.ScanThrownTypes(state);
        scanner.scanResources(statement);
        scanner.scan(statement.getBlock(), null);
        return scanner.getThrownTypes();
    }

    private static Set<Type> thrownBy(Tree body, VisitorState state) {
        ASTHelpers.ScanThrownTypes scanner = new ASTHelpers.ScanThrownTypes(state);
        scanner.scan(body, null);
        return scanner.getThrownTypes();
    }

    private static List<Type> checked(Set<Type> thrown, VisitorState state) {
        return thrown.stream().filter(type -> ASTHelpers.isCheckedExceptionType(type, state)).toList();
    }

    private static boolean allClasses(Collection<Type> types) {
        return types.stream().allMatch(type -> type.hasTag(TypeTag.CLASS));
    }

    private static List<? extends Tree> alternatives(Tree type) {
        return type instanceof UnionTypeTree union ? union.getTypeAlternatives() : List.of(type);
    }

    private static boolean testFramework(Symbol.MethodSymbol symbol) {
        return symbol.getAnnotationMirrors().stream()
            .anyMatch(annotation -> KnownTypes.declaredIn(annotation.type.tsym, List.of("org.junit")));
    }

    private static String simpleName(Type type) {
        return type.tsym.getSimpleName().toString();
    }

    private Description message(Tree tree, String message) {
        return this.buildDescription(tree).setMessage(message).build();
    }
}

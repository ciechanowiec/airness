package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.VariableTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import java.io.Serial;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.lang.model.element.ElementKind;

/**
 * Keeps every type a member's signature names at least as visible as the member.
 *
 * <p>A public or protected method or field whose type, parameter, thrown exception or type bound is a class
 * its callers cannot see offers them a member they cannot use as declared: they cannot name the value it
 * returns, build the argument it takes or catch what it throws. Either the member is wider than its use, or
 * the type is narrower than its role, and the signature leaves a reader guessing which.
 *
 * <p>The visibility of a nested class is the narrowest of its own and that of every class around it. The
 * check reads members declared public or protected outside a private, local or anonymous class, and leaves out
 * the members the compiler or Lombok writes and the members a record derives from its components.
 */
@BugPattern(
    summary = "A public or protected member names a type in its signature that its callers cannot see",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessSignatureTypeIsVisible extends BugChecker implements MethodTreeMatcher, VariableTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final int PRIVATE = 1;
    private static final int PACKAGE = 2;
    private static final int PROTECTED = 3;
    private static final int PUBLIC = 4;

    private static final List<Level> LEVELS = List.of(
        new Level(Flags.PUBLIC, PUBLIC), new Level(Flags.PROTECTED, PROTECTED), new Level(Flags.PRIVATE, PRIVATE)
    );

    @Override
    public Description matchMethod(MethodTree method, VisitorState state) {
        Symbol.MethodSymbol symbol = ASTHelpers.getSymbol(method);
        Stream<Type> signature = Stream.of(
            Stream.of(symbol.getReturnType()),
            symbol.getParameters().stream().map(Symbol::asType),
            symbol.getThrownTypes().stream(),
            symbol.getTypeParameters().stream().flatMap(parameter -> parameter.getBounds().stream())
        ).flatMap(types -> types);
        return this.judge(method, symbol, signature, state);
    }

    @Override
    public Description matchVariable(VariableTree variable, VisitorState state) {
        Symbol.VarSymbol symbol = ASTHelpers.getSymbol(variable);
        return symbol.getKind() == ElementKind.FIELD
            ? this.judge(variable, symbol, Stream.of(symbol.asType()), state) : Description.NO_MATCH;
    }

    private Description judge(Tree member, Symbol symbol, Stream<Type> signature, VisitorState state) {
        Symbol.ClassSymbol owner = symbol.enclClass();
        int exposure = Math.min(level(symbol), visibility(owner));
        boolean exposed = level(symbol) >= PROTECTED && exposure > PRIVATE;
        boolean written = (symbol.flags() & Flags.RECORD) == 0 && !Members.generated(symbol, state);
        boolean judged = exposed && written && !owner.isDirectlyOrIndirectlyLocal();
        Stream<Type> judgedSignature = judged ? signature : Stream.empty();
        return judgedSignature.flatMap(AirnessSignatureTypeIsVisible::named)
            .filter(named -> visibility(named) < exposure)
            .findFirst()
            .map(named -> this.describe(member, symbol, named))
            .orElse(Description.NO_MATCH);
    }

    private Description describe(Tree member, Symbol symbol, Symbol named) {
        String message = "%s names %s, which its callers cannot see".formatted(
            symbol.getSimpleName(), named.getSimpleName()
        );
        return this.buildDescription(member).setMessage(message).build();
    }

    private static Stream<Symbol.ClassSymbol> named(Type type) {
        return switch (type) {
            case Type.ArrayType array -> named(array.getComponentType());
            case Type.WildcardType wildcard -> Optional.ofNullable(wildcard.type).stream()
                .flatMap(AirnessSignatureTypeIsVisible::named);
            case Type.ClassType classType when classType.tsym instanceof Symbol.ClassSymbol declaration ->
                Stream.concat(
                    Stream.of(declaration),
                    classType.getTypeArguments().stream().flatMap(AirnessSignatureTypeIsVisible::named)
                );
            default -> Stream.empty();
        };
    }

    private static int visibility(Symbol.ClassSymbol type) {
        int own = level(type);
        Symbol around = type.owner;
        return around instanceof Symbol.ClassSymbol enclosing ? Math.min(own, visibility(enclosing)) : own;
    }

    private static int level(Symbol symbol) {
        return LEVELS.stream()
            .filter(level -> (symbol.flags() & level.flag()) != 0)
            .map(Level::rank)
            .findFirst()
            .orElse(PACKAGE);
    }

    private record Level(long flag, int rank) {
    }
}

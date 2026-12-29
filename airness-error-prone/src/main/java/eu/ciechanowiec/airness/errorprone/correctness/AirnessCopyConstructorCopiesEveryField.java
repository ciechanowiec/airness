package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import java.io.Serial;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Copies every field a copy constructor is meant to copy.
 *
 * <p>A constructor whose only parameter is an instance of its own class promises a copy of that instance. A
 * field it leaves out keeps its default in the copy, which differs from the original in a way no caller can
 * see from the call, and a field added to the class later is the one most often forgotten here.
 *
 * <p>The fields read are the instance fields of the class, except a {@code transient} one, which is not part
 * of the object's state, and a {@code final} one with an initializer, which the constructor cannot assign. A
 * field counts as copied when the constructor assigns it or calls a method on it. A constructor that stores
 * the parameter itself is linking to another instance rather than copying it, and one that delegates to
 * {@code this(...)} or calls an instance method of its own may copy through that call, so both pass, and so
 * does a record, whose constructors are its components.
 */
@BugPattern(
    summary = "A copy constructor copies every field of the instance it is given",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessCopyConstructorCopiesEveryField extends BugChecker implements MethodTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Description matchMethod(MethodTree constructor, VisitorState state) {
        Symbol.MethodSymbol symbol = ASTHelpers.getSymbol(constructor);
        return Optional.ofNullable(constructor.getBody())
            .filter(_ -> copying(symbol, state))
            .map(body -> this.judge(constructor, body, symbol, state))
            .orElse(Description.NO_MATCH);
    }

    private Description judge(MethodTree constructor, Tree body, Symbol.MethodSymbol symbol, VisitorState state) {
        Copied copied = new Copied(symbol.enclClass(), symbol.getParameters().getFirst());
        copied.scan(body, null);
        List<String> missed = Optional.ofNullable(state.findEnclosing(ClassTree.class)).stream()
            .flatMap(declaration -> declaration.getMembers().stream())
            .filter(VariableTree.class::isInstance)
            .map(VariableTree.class::cast)
            .filter(AirnessCopyConstructorCopiesEveryField::copyable)
            .map(ASTHelpers::getSymbol)
            .filter(field -> !copied.copies(field))
            .map(field -> field.getSimpleName().toString())
            .toList();
        boolean incomplete = !copied.opaque() && !missed.isEmpty();
        return incomplete ? this.buildDescription(constructor)
            .setMessage("The copy constructor does not copy %s".formatted(String.join(", ", missed)))
            .build() : Description.NO_MATCH;
    }

    private static boolean copying(Symbol.MethodSymbol symbol, VisitorState state) {
        Symbol.ClassSymbol owner = symbol.enclClass();
        boolean single = symbol.isConstructor() && symbol.getParameters().size() == 1;
        boolean authored = !ASTHelpers.isRecord(owner) && !Members.generated(symbol, state);
        return single && authored && ASTHelpers.isSameType(
            state.getTypes().erasure(symbol.getParameters().getFirst().asType()),
            state.getTypes().erasure(owner.asType()), state
        );
    }

    private static boolean copyable(VariableTree field) {
        long flags = ASTHelpers.getSymbol(field).flags();
        boolean initializedConstant = (flags & Flags.FINAL) != 0
            && Optional.ofNullable(field.getInitializer()).isPresent();
        return (flags & (Flags.STATIC | Flags.TRANSIENT)) == 0 && !initializedConstant;
    }

    private static final class Copied extends TreeScanner<@Nullable Void, @Nullable Void> {

        private final Symbol.ClassSymbol owner;
        private final Symbol source;
        private final Set<Symbol> fields;
        private final List<Tree> opaque;

        Copied(Symbol.ClassSymbol owner, Symbol source) {
            this.owner = owner;
            this.source = source;
            this.fields = new HashSet<>();
            this.opaque = new ArrayList<>();
        }

        boolean copies(Symbol field) {
            return this.fields.contains(field);
        }

        boolean opaque() {
            return !this.opaque.isEmpty();
        }

        @Override
        public @Nullable Void visitAssignment(AssignmentTree assignment, @Nullable Void unused) {
            this.assign(assignment.getVariable());
            boolean linked = ASTHelpers.stripParentheses(assignment.getExpression()) instanceof IdentifierTree value
                && this.source.equals(ASTHelpers.getSymbol(value));
            if (linked) {
                this.opaque.add(assignment);
            }
            return super.visitAssignment(assignment, null);
        }

        @Override
        public @Nullable Void visitCompoundAssignment(CompoundAssignmentTree assignment, @Nullable Void unused) {
            this.assign(assignment.getVariable());
            return super.visitCompoundAssignment(assignment, null);
        }

        @Override
        public @Nullable Void visitMethodInvocation(MethodInvocationTree call, @Nullable Void unused) {
            if (delegates(call) || ownMethod(call)) {
                this.opaque.add(call);
            }
            Optional.ofNullable(ASTHelpers.getReceiver(call)).ifPresent(this::assign);
            return super.visitMethodInvocation(call, null);
        }

        private static boolean delegates(MethodInvocationTree call) {
            return call.getMethodSelect() instanceof IdentifierTree identifier
                && identifier.getName().contentEquals("this");
        }

        private static boolean ownMethod(MethodInvocationTree call) {
            Symbol.MethodSymbol method = ASTHelpers.getSymbol(call);
            boolean instance = !method.isConstructor() && !ASTHelpers.isStatic(method);
            return instance && onItself(call.getMethodSelect());
        }

        private static boolean onItself(ExpressionTree reference) {
            return switch (ASTHelpers.stripParentheses(reference)) {
                case IdentifierTree _ -> true;
                case MemberSelectTree select -> itself(select.getExpression());
                default -> false;
            };
        }

        private static boolean itself(ExpressionTree qualifier) {
            return ASTHelpers.stripParentheses(qualifier) instanceof IdentifierTree identifier
                && Members.namesItself(identifier.getName());
        }

        private void assign(ExpressionTree variable) {
            ExpressionTree target = ASTHelpers.stripParentheses(variable);
            Optional.ofNullable(ASTHelpers.getSymbol(target))
                .filter(field -> this.owner.equals(field.owner))
                .filter(_ -> onItself(target))
                .ifPresent(this.fields::add);
        }
    }
}

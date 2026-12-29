package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MemberSelectTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.TypeCastTree;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import java.io.Serial;
import java.util.Optional;
import javax.lang.model.element.ElementKind;

/**
 * Keeps a private or protected instance field of an object to the class that declares it.
 *
 * <p>The language lets a class read and assign the private fields of a class nested with it, and a subclass or
 * a class of the same package the protected fields of another object. Such an access ties the two classes to how
 * one of them stores its state, and passes over whatever its methods check, copy or compute. For a record it
 * passes over the accessor, which may answer something other than the field holds.
 *
 * <p>The declaring class itself, its lambdas included, may reach into another of its instances, as
 * {@code equals} and a copy do, but a nested, anonymous or inheriting class counts as another class. An object
 * may reach its own fields however it names itself: through {@code this}, {@code super}, the instance around it
 * or a cast of any of them. A static field belongs to no object, so it passes too.
 */
@BugPattern(
    summary = "Ask another object through its methods rather than reading or assigning its private or protected field",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessFieldStaysInItsClass extends BugChecker implements MemberSelectTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Description matchMemberSelect(MemberSelectTree access, VisitorState state) {
        return Optional.<Symbol>ofNullable(ASTHelpers.getSymbol(access))
            .filter(AirnessFieldStaysInItsClass::guarded)
            .filter(_ -> !itself(access.getExpression()))
            .filter(field -> !writtenInItsClass(field, state))
            .map(_ -> this.describeMatch(access))
            .orElse(Description.NO_MATCH);
    }

    private static boolean guarded(Symbol member) {
        boolean instanceField = member.getKind() == ElementKind.FIELD && !ASTHelpers.isStatic(member);
        return instanceField && (member.flags() & (Flags.PRIVATE | Flags.PROTECTED)) != 0;
    }

    private static boolean itself(ExpressionTree qualifier) {
        return switch (ASTHelpers.stripParentheses(qualifier)) {
            case IdentifierTree identifier -> Members.namesItself(identifier.getName());
            case MemberSelectTree select -> Members.namesItself(select.getIdentifier());
            case TypeCastTree cast -> itself(cast.getExpression());
            default -> false;
        };
    }

    private static boolean writtenInItsClass(Symbol field, VisitorState state) {
        return Optional.ofNullable(ASTHelpers.findEnclosingNode(state.getPath(), ClassTree.class))
            .map(ASTHelpers::getSymbol)
            .filter(field.owner::equals)
            .isPresent();
    }
}

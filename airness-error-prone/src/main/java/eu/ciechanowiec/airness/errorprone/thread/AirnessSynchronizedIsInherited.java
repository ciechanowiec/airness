package eu.ciechanowiec.airness.errorprone.thread;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.MethodTree;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import java.io.Serial;
import java.util.Set;
import javax.lang.model.element.Modifier;

/**
 * Declares an override {@code synchronized} only where a method it overrides is.
 *
 * <p>An override of a synchronized method has to hold the same lock, because its callers rely on it. Any other
 * method that takes the lock of its whole object hides which state the lock guards, and shares it with every caller
 * that locks the object too. The syntax alone tells a new lock from an inherited one only where the method overrides
 * nothing, so this check reads the overridden methods and reports an override that adds the lock itself.
 */
@BugPattern(
    summary = "Declare an override synchronized only where a method it overrides is, and make any other"
        + " synchronization explicit",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessSynchronizedIsInherited extends BugChecker implements MethodTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Description matchMethod(MethodTree method, VisitorState state) {
        MethodSymbol symbol = ASTHelpers.getSymbol(method);
        Set<MethodSymbol> overridden = ASTHelpers.findSuperMethods(symbol, state.getTypes());
        boolean introduced = locks(symbol) && !overridden.isEmpty()
            && overridden.stream().noneMatch(AirnessSynchronizedIsInherited::locks);
        return introduced ? this.describeMatch(method) : Description.NO_MATCH;
    }

    private static boolean locks(MethodSymbol method) {
        return method.getModifiers().contains(Modifier.SYNCHRONIZED);
    }
}

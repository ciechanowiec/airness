package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.LambdaExpressionTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import java.io.Serial;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Orders two values by what both of them hold.
 *
 * <p>A comparator that never reads one of its arguments returns the same answer for every value in that
 * position, so it cannot be antisymmetric: it says that {@code a} precedes {@code b} and that {@code b}
 * precedes {@code a} at once, and a sort given it may throw or leave the values in any order. The usual cause
 * is a copied line that compares the first argument with itself.
 *
 * <p>The check reads a {@code compare} that implements {@code Comparator} and a comparator lambda. A
 * comparator that reads neither argument is a constant ordering, which is consistent, so it passes.
 */
@BugPattern(
    summary = "A comparator that ignores one of its arguments cannot order the two, so read both",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessComparatorReadsBothArguments extends BugChecker
                                                       implements MethodTreeMatcher, LambdaExpressionTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Description matchMethod(MethodTree method, VisitorState state) {
        return Members.comparesTwo(ASTHelpers.getSymbol(method), state)
            ? this.judge(method, method.getParameters(), method.getBody()) : Description.NO_MATCH;
    }

    @Override
    public Description matchLambdaExpression(LambdaExpressionTree lambda, VisitorState state) {
        return Members.isComparator(lambda)
            ? this.judge(lambda, lambda.getParameters(), lambda.getBody()) : Description.NO_MATCH;
    }

    private Description judge(Tree comparator, List<? extends VariableTree> parameters, @Nullable Tree body) {
        Set<Symbol> read = read(body);
        List<String> ignored = parameters.stream()
            .map(ASTHelpers::getSymbol)
            .filter(parameter -> !read.contains(parameter))
            .map(parameter -> parameter.getSimpleName().toString())
            .toList();
        boolean partial = Optional.ofNullable(body).isPresent() && !ignored.isEmpty()
            && ignored.size() < parameters.size();
        return partial ? this.buildDescription(comparator).setMessage(
            "The comparator ignores its argument %s, so it cannot order the two".formatted(ignored.getFirst())
        ).build() : Description.NO_MATCH;
    }

    private static Set<Symbol> read(@Nullable Tree body) {
        Set<Symbol> read = new HashSet<>();
        new TreeScanner<@Nullable Void, @Nullable Void>() {

            @Override
            public @Nullable Void visitIdentifier(IdentifierTree identifier, @Nullable Void unused) {
                Optional.ofNullable(ASTHelpers.getSymbol(identifier)).ifPresent(read::add);
                return super.visitIdentifier(identifier, null);
            }
        }.scan(body, null);
        return read;
    }
}

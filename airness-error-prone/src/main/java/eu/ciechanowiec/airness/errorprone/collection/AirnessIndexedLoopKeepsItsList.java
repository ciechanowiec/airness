package eu.ciechanowiec.airness.errorprone.collection;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.BreakTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import java.io.Serial;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Keeps an ascending loop over the indices of a list from removing the list's elements as it goes.
 *
 * <p>A removal moves every later element one place down. In a loop that steps its index up while it reads
 * {@code list.size()}, removing at the index moves the next element into the place the loop has just left, so
 * that element is never visited. In a loop whose bound holds the size the list had before the loop, any removal
 * leaves the bound past the end, and the last steps fail or read the wrong elements. A loop that changes its
 * index or its bound in the body, and a removal followed at once by {@code break}, {@code return} or
 * {@code throw}, which ends the loop, are left alone. Remove with {@code removeIf}, through an iterator, or by
 * walking the indices down.
 */
@BugPattern(
    summary = "Do not remove elements of a list inside an ascending loop over its indices, which then misses elements",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessIndexedLoopKeepsItsList extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String LIST = List.class.getName();

    private static final Matcher<ExpressionTree> REMOVE = MethodMatchers.instanceMethod()
        .onDescendantOf(LIST)
        .named("remove");

    private static final Matcher<ExpressionTree> REMOVE_AT = MethodMatchers.instanceMethod()
        .onDescendantOf(LIST)
        .named("remove")
        .withParameters("int");

    private static final Matcher<ExpressionTree> SIZE = MethodMatchers.instanceMethod()
        .onDescendantOf("java.util.Collection")
        .named("size")
        .withNoParameters();

    private static final Set<Tree.Kind> INCREMENTS = Set.of(Tree.Kind.POSTFIX_INCREMENT, Tree.Kind.PREFIX_INCREMENT);

    private static final Set<Tree.Kind> STEPS = Set.of(
        Tree.Kind.POSTFIX_INCREMENT, Tree.Kind.PREFIX_INCREMENT, Tree.Kind.POSTFIX_DECREMENT, Tree.Kind.PREFIX_DECREMENT
    );

    private static final String SKIPS = "Removing at the loop index moves the next element into its place, where the"
        + " loop no longer looks. Remove with removeIf or through an iterator, or walk the indices down";

    private static final String RUNS_PAST = "The loop bound keeps the size the list had before the loop, so after a"
        + " removal the index runs past its end. Remove with removeIf or through an iterator";

    @Override
    public Description matchMethodInvocation(MethodInvocationTree removal, VisitorState state) {
        if (!REMOVE.matches(removal, state) || endsTheLoop(state.getPath())) {
            return Description.NO_MATCH;
        }
        return Optional.ofNullable(ASTHelpers.getReceiver(removal))
            .map(ASTHelpers::getSymbol)
            .filter(Symbol.VarSymbol.class::isInstance)
            .flatMap(list -> verdict(removal, list, state))
            .map(message -> this.buildDescription(removal).setMessage(message).build())
            .orElse(Description.NO_MATCH);
    }

    /**
     * The message for the first enclosing loop, within the same method, lambda or class body, whose body holds
     * the removal and whose indices the removal disturbs.
     */
    private static Optional<String> verdict(MethodInvocationTree removal, Symbol list, VisitorState state) {
        return Stream.iterate(state.getPath(), Objects::nonNull, TreePath::getParentPath)
            .takeWhile(path -> !isBoundary(path.getLeaf()))
            .filter(AirnessIndexedLoopKeepsItsList::isLoopBody)
            .map(path -> verdict(removal, list, path.getParentPath(), state))
            .flatMap(Optional::stream)
            .findFirst();
    }

    private static Optional<String> verdict(
        MethodInvocationTree removal, Symbol list, TreePath loopPath, VisitorState state
    ) {
        ForLoopTree loop = (ForLoopTree) loopPath.getLeaf();
        return Counting.of(loop)
            .filter(counting -> !assigns(loop.getStatement(), counting.symbols()))
            .flatMap(counting -> counting.verdict(removal, list, loopPath, state));
    }

    private static boolean isLoopBody(TreePath path) {
        return path.getParentPath().getLeaf() instanceof ForLoopTree loop && loop.getStatement().equals(path.getLeaf());
    }

    private static boolean isBoundary(Tree tree) {
        return tree instanceof MethodTree || tree instanceof LambdaExpressionTree || tree instanceof ClassTree;
    }

    /**
     * Whether the statement holding the removal leaves the loop, or is followed at once by a statement that
     * does, so the removal happens at most once.
     */
    private static boolean endsTheLoop(TreePath removal) {
        return Stream.iterate(removal, Objects::nonNull, TreePath::getParentPath)
            .filter(path -> path.getLeaf() instanceof StatementTree)
            .findFirst()
            .filter(statement -> leaves(statement.getLeaf()) || nextLeaves(statement))
            .isPresent();
    }

    private static Optional<StatementTree> following(TreePath statement) {
        if (!(statement.getParentPath().getLeaf() instanceof BlockTree block)) {
            return Optional.empty();
        }
        List<? extends StatementTree> statements = block.getStatements();
        return statements.stream()
            .skip(statements.indexOf(statement.getLeaf()) + 1L)
            .findFirst()
            .map(StatementTree.class::cast);
    }

    private static boolean nextLeaves(TreePath statement) {
        return following(statement).filter(AirnessIndexedLoopKeepsItsList::leaves).isPresent();
    }

    private static boolean leaves(Tree statement) {
        return statement instanceof BreakTree || statement instanceof ReturnTree || statement instanceof ThrowTree;
    }

    private static boolean assigns(Tree body, Set<Symbol> symbols) {
        return Boolean.TRUE.equals(new Assignments(symbols).scan(body, null));
    }

    private static @Nullable Symbol symbol(ExpressionTree tree) {
        return ASTHelpers.getSymbol(ASTHelpers.stripParentheses(tree));
    }

    /**
     * A loop that steps an index up by one while it stays below a bound, or at most at it.
     *
     * @param counter   the index
     * @param bound     what the index stays below, or at most at
     * @param inclusive whether the index may reach the bound
     */
    private record Counting(Symbol counter, ExpressionTree bound, boolean inclusive) {

        static Optional<Counting> of(ForLoopTree loop) {
            return Optional.ofNullable(loop.getCondition())
                .map(ASTHelpers::stripParentheses)
                .filter(BinaryTree.class::isInstance)
                .map(BinaryTree.class::cast)
                .flatMap(Counting::fromCondition)
                .filter(counting -> loop.getUpdate().size() == 1 && counting.stepsUp(loop.getUpdate().getFirst()));
        }

        private static Optional<Counting> fromCondition(BinaryTree condition) {
            ExpressionTree left = condition.getLeftOperand();
            ExpressionTree right = condition.getRightOperand();
            return switch (condition.getKind()) {
                case LESS_THAN -> counting(left, right, false);
                case GREATER_THAN -> counting(right, left, false);
                case LESS_THAN_EQUAL -> counting(left, right, true);
                case GREATER_THAN_EQUAL -> counting(right, left, true);
                default -> Optional.empty();
            };
        }

        private static Optional<Counting> counting(ExpressionTree counter, ExpressionTree bound, boolean inclusive) {
            return Optional.ofNullable(symbol(counter))
                .filter(Symbol.VarSymbol.class::isInstance)
                .map(index -> new Counting(index, bound, inclusive));
        }

        private boolean stepsUp(ExpressionStatementTree update) {
            return switch (update.getExpression()) {
                case UnaryTree unary -> INCREMENTS.contains(unary.getKind()) && this.isCounter(unary.getExpression());
                case CompoundAssignmentTree compound -> compound.getKind() == Tree.Kind.PLUS_ASSIGNMENT
                    && this.isCounter(compound.getVariable()) && isOne(compound.getExpression());
                case AssignmentTree assignment -> this.isCounter(assignment.getVariable())
                    && this.addsOne(assignment.getExpression());
                default -> false;
            };
        }

        private boolean addsOne(ExpressionTree expression) {
            return ASTHelpers.stripParentheses(expression) instanceof BinaryTree sum && sum.getKind() == Tree.Kind.PLUS
                && this.isCounterPlusOne(sum.getLeftOperand(), sum.getRightOperand());
        }

        private boolean isCounterPlusOne(ExpressionTree left, ExpressionTree right) {
            boolean counterFirst = this.isCounter(left) && isOne(right);
            boolean oneFirst = isOne(left) && this.isCounter(right);
            return counterFirst || oneFirst;
        }

        private boolean isCounter(ExpressionTree tree) {
            return this.counter.equals(symbol(tree));
        }

        private static boolean isOne(ExpressionTree tree) {
            return Integer.valueOf(1).equals(ASTHelpers.constValue(tree));
        }

        Set<Symbol> symbols() {
            return Stream.of(this.counter, symbol(this.bound)).filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
        }

        Optional<String> verdict(MethodInvocationTree removal, Symbol list, TreePath loopPath, VisitorState state) {
            boolean atTheIndex = REMOVE_AT.matches(removal, state) && this.isCounter(removal.getArguments().getFirst());
            if (atTheIndex && this.isSizeOf(this.bound, list, state)) {
                return Optional.of(SKIPS);
            }
            return Optional.ofNullable(symbol(this.bound))
                .filter(_ -> ASTHelpers.stripParentheses(this.bound) instanceof IdentifierTree)
                .flatMap(local -> initializer(local, loopPath))
                .filter(initializer -> this.isSizeOf(initializer, list, state))
                .map(_ -> RUNS_PAST);
        }

        /**
         * Whether a bound is the size of the list, or one less than it for a bound the index may reach.
         */
        private boolean isSizeOf(ExpressionTree tree, Symbol list, VisitorState state) {
            return Optional.of(ASTHelpers.stripParentheses(tree))
                .flatMap(limit -> this.inclusive ? lessOne(limit) : Optional.of(limit))
                .map(ASTHelpers::stripParentheses)
                .filter(size -> SIZE.matches(size, state))
                .map(ASTHelpers::getReceiver)
                .map(ASTHelpers::getSymbol)
                .filter(list::equals)
                .isPresent();
        }

        private static Optional<ExpressionTree> lessOne(ExpressionTree bound) {
            return Optional.of(bound)
                .filter(BinaryTree.class::isInstance)
                .map(BinaryTree.class::cast)
                .filter(difference -> difference.getKind() == Tree.Kind.MINUS && isOne(difference.getRightOperand()))
                .map(BinaryTree::getLeftOperand);
        }

        /**
         * The initializer of a local the loop declares, or that a block around the loop declares among its own
         * statements.
         */
        private static Optional<ExpressionTree> initializer(Symbol bound, TreePath loopPath) {
            return Stream.iterate(loopPath, Objects::nonNull, TreePath::getParentPath)
                .map(TreePath::getLeaf)
                .takeWhile(tree -> !isBoundary(tree))
                .flatMap(Counting::declarations)
                .filter(declaration -> bound.equals(ASTHelpers.getSymbol(declaration)))
                .map(VariableTree::getInitializer)
                .filter(Objects::nonNull)
                .findFirst();
        }

        private static Stream<VariableTree> declarations(Tree tree) {
            List<? extends StatementTree> statements = switch (tree) {
                case ForLoopTree loop -> loop.getInitializer();
                case BlockTree block -> block.getStatements();
                default -> List.of();
            };
            return statements.stream().filter(VariableTree.class::isInstance).map(VariableTree.class::cast);
        }
    }

    /**
     * Finds a write to any of the given variables.
     */
    private static final class Assignments extends TreeScanner<@Nullable Boolean, @Nullable Void> {

        private final Set<Symbol> symbols;

        Assignments(Set<Symbol> symbols) {
            this.symbols = symbols;
        }

        @Override
        public Boolean visitAssignment(AssignmentTree assignment, @Nullable Void unused) {
            return this.found(assignment.getVariable(), super.visitAssignment(assignment, null));
        }

        @Override
        public Boolean visitCompoundAssignment(CompoundAssignmentTree assignment, @Nullable Void unused) {
            return this.found(assignment.getVariable(), super.visitCompoundAssignment(assignment, null));
        }

        @Override
        public Boolean visitUnary(UnaryTree unary, @Nullable Void unused) {
            Boolean inside = super.visitUnary(unary, null);
            return STEPS.contains(unary.getKind())
                ? this.found(unary.getExpression(), inside)
                : Boolean.TRUE.equals(inside);
        }

        @Override
        public Boolean reduce(@Nullable Boolean first, @Nullable Boolean second) {
            return Boolean.TRUE.equals(first) || Boolean.TRUE.equals(second);
        }

        private boolean found(ExpressionTree variable, @Nullable Boolean inside) {
            return Boolean.TRUE.equals(inside)
                || Optional.ofNullable(symbol(variable)).filter(this.symbols::contains).isPresent();
        }
    }
}

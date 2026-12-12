package eu.ciechanowiec.airness.errorprone;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MemberReferenceTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.NewClassTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.TypeTag;
import java.io.Serial;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Runs work on virtual threads rather than on platform threads and the pools that hold them.
 *
 * <p>On the Java this harness requires, a virtual thread blocks without holding an operating-system thread,
 * so a pool sized to ration platform threads rations nothing worth rationing, and a pool of virtual threads
 * is wrong in itself. Reported are the {@code Executors} factories that build a platform pool or a platform
 * thread factory, a new {@link Thread} of any class, {@link Thread#ofPlatform()}, and a new
 * {@code ThreadPoolExecutor}, {@code ScheduledThreadPoolExecutor}, {@code ForkJoinPool}, {@code Timer},
 * Spring {@code ThreadPoolTaskExecutor} or {@code ThreadPoolTaskScheduler}, whether written as a call, a
 * construction or a method reference.
 *
 * <p>Three forms are not reported. The first is {@link Thread#Thread(ThreadGroup, Runnable, String, long)} with a
 * positive constant stack size, because a stack of a chosen size is the one thing a virtual thread cannot have.
 * The second is a new {@link Thread} written directly, parentheses aside, as the argument of
 * {@link Runtime#addShutdownHook(Thread)}, because the JDK skips a virtual hook whose scheduler has already
 * stopped. The third is a scheduled pool, built by
 * {@link java.util.concurrent.Executors#newScheduledThreadPool(int, java.util.concurrent.ThreadFactory)},
 * {@link java.util.concurrent.Executors#newSingleThreadScheduledExecutor(java.util.concurrent.ThreadFactory)} or
 * a constructor of {@link java.util.concurrent.ScheduledThreadPoolExecutor}, whose thread factory argument is
 * written in place as a call of {@link Thread.Builder#factory()} on a {@link Thread.Builder.OfVirtual}, the
 * builder that {@link Thread#ofVirtual()} returns and that naming its threads keeps, because the JDK has no other
 * scheduler of delayed and periodic work and every thread that pool starts is then virtual. A thread built
 * elsewhere and handed to the hook later stays reported, and so does a scheduled pool given a factory held in a
 * variable or a field, since only the written form proves the hook or the factory. Every other pool stays reported
 * with a virtual factory too, because {@link java.util.concurrent.Executors#newVirtualThreadPerTaskExecutor()}
 * already runs its work.
 * Parallel streams and the common {@code ForkJoinPool} remain the place for work that is bound by the
 * processor. The check admits no suppression.
 */
@BugPattern(
    summary = "Run the work on a virtual thread: in a Spring module on the AsyncTaskExecutor Spring Boot configures,"
        + " injected with @Qualifier(\"applicationTaskExecutor\"), or on its TaskScheduler, elsewhere on"
        + " Executors.newVirtualThreadPerTaskExecutor() or Thread.ofVirtual(), delayed and periodic work on a scheduled"
        + " pool given Thread.ofVirtual().factory() in place, and work bound by the processor on a parallel stream",
    severity = BugPattern.SeverityLevel.ERROR,
    suppressionAnnotations = {}
)
public final class AirnessThreadIsVirtual extends BugChecker
                                          implements MethodInvocationTreeMatcher, NewClassTreeMatcher,
                                          MemberReferenceTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String THREAD = "java.lang.Thread";

    private static final String EXECUTORS = "java.util.concurrent.Executors";

    private static final Set<String> PLATFORM_FACTORIES = Set.of(
        "newFixedThreadPool", "newCachedThreadPool", "newSingleThreadExecutor", "newScheduledThreadPool",
        "newSingleThreadScheduledExecutor", "newWorkStealingPool", "defaultThreadFactory"
    );

    private static final List<String> PLATFORM_TYPES = List.of(
        THREAD, "java.util.concurrent.ThreadPoolExecutor", "java.util.concurrent.ForkJoinPool", "java.util.Timer",
        "org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor",
        "org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler"
    );

    private static final Set<String> SCHEDULED_FACTORIES = Set.of(
        "newScheduledThreadPool", "newSingleThreadScheduledExecutor"
    );

    private static final String SCHEDULED_POOL = "java.util.concurrent.ScheduledThreadPoolExecutor";

    private static final Matcher<ExpressionTree> VIRTUAL_FACTORY = MethodMatchers.instanceMethod()
        .onDescendantOf("java.lang.Thread$Builder$OfVirtual").named("factory").withNoParameters();

    private static final Matcher<ExpressionTree> SHUTDOWN_HOOK = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.Runtime").named("addShutdownHook");

    private static final int STACK_SIZE = 3;

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        Symbol.MethodSymbol method = ASTHelpers.getSymbol(call);
        boolean scheduled = SCHEDULED_FACTORIES.contains(method.getSimpleName().toString())
            && virtuallyMade(call.getArguments(), state);
        return factory(method) && !scheduled ? this.describeMatch(call) : Description.NO_MATCH;
    }

    @Override
    public Description matchMemberReference(MemberReferenceTree reference, VisitorState state) {
        Symbol.MethodSymbol method = ASTHelpers.getSymbol(reference);
        boolean constructed = method.isConstructor() && KnownTypes.isAnyOf(method.owner.type, PLATFORM_TYPES, state);
        return constructed || factory(method) ? this.describeMatch(reference) : Description.NO_MATCH;
    }

    @Override
    public Description matchNewClass(NewClassTree creation, VisitorState state) {
        Symbol.MethodSymbol constructor = ASTHelpers.getSymbol(creation);
        boolean platform = KnownTypes.isAnyOf(ASTHelpers.getType(creation.getIdentifier()), PLATFORM_TYPES, state);
        boolean scheduled = SCHEDULED_POOL.equals(constructor.owner.getQualifiedName().toString())
            && virtuallyMade(creation.getArguments(), state);
        boolean exempt = sized(creation, constructor) || scheduled || hooked(state);
        return platform && !exempt ? this.describeMatch(creation) : Description.NO_MATCH;
    }

    private static boolean factory(Symbol.MethodSymbol method) {
        String owner = method.owner.getQualifiedName().toString();
        String name = method.getSimpleName().toString();
        boolean pool = EXECUTORS.equals(owner) && PLATFORM_FACTORIES.contains(name);
        boolean builder = THREAD.equals(owner) && "ofPlatform".equals(name);
        return method.isStatic() && (pool || builder);
    }

    private static boolean sized(NewClassTree creation, Symbol.MethodSymbol constructor) {
        boolean takesStack = THREAD.equals(constructor.owner.getQualifiedName().toString())
            && constructor.getParameters().size() > STACK_SIZE
            && constructor.getParameters().get(STACK_SIZE).type.hasTag(TypeTag.LONG);
        return takesStack && positive(creation.getArguments().get(STACK_SIZE));
    }

    private static boolean virtuallyMade(List<? extends ExpressionTree> arguments, VisitorState state) {
        return arguments.stream()
            .map(ASTHelpers::stripParentheses)
            .anyMatch(argument -> VIRTUAL_FACTORY.matches(argument, state));
    }

    private static boolean hooked(VisitorState state) {
        return enclosing(state.getPath()) instanceof ExpressionTree call && SHUTDOWN_HOOK.matches(call, state);
    }

    private static Tree enclosing(TreePath path) {
        TreePath parent = path.getParentPath();
        return parent.getLeaf() instanceof ParenthesizedTree ? enclosing(parent) : parent.getLeaf();
    }

    private static boolean positive(ExpressionTree size) {
        return Optional.ofNullable(ASTHelpers.constValue(size, Number.class))
            .filter(value -> value.longValue() > 0)
            .isPresent();
    }
}

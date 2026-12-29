package eu.ciechanowiec.airness.errorprone.spring;

import com.google.errorprone.VisitorState;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * What a handler answers with, and which values of the request stand in it as they were sent.
 *
 * <p>A value stands in the answer when a returned expression is that value, or puts it together with other text: a
 * concatenation, a condition, {@code format}, {@code join}, a builder or a response entity, through a local variable
 * that is assigned once or directly. A call that changes no character that matters, such as {@code strip}, leaves the
 * value what it was. Every other call is a step after which the value is no longer the one that was sent.
 *
 * @param returned the expressions the handler returns, leaving out those of a lambda or a nested class
 * @param locals   the local variables that hold one value from their declaration on, with that value
 * @param sent     the parameters the caller fills, leaving out those the handler judges in a condition
 * @param text     whether the handler names a media type that a browser shows as something other than a page
 */
record ReturnedText(
    List<ExpressionTree> returned, Map<Symbol, ExpressionTree> locals, Set<Symbol> sent, boolean text
) {

    // A browser runs a script of the XHTML namespace in plain XML, and shows a feed as text.
    private static final Pattern PAGE = Pattern.compile("(?i)html|svg|(?:application|text)[/_]xml|\\*/\\*|\\bALL\\b");

    private static final String CONTENT_TYPE = "content-type";

    private static final Set<String> CONTENT_TYPES = Set.of("contentType", "setContentType");

    private static final Set<String> HEADERS = Set.of("add", "header", "set", "setHeader");

    // The calls whose answer holds their arguments, by the type that declares them.
    private static final Map<String, Set<String>> HOLDING = Map.of(
        "java.lang.String", Set.of("concat", "format", "formatted", "join", "valueOf"),
        "java.lang.StringBuilder", Set.of("append"),
        "java.lang.StringBuffer", Set.of("append"),
        "java.util.Objects", Set.of("requireNonNull", "requireNonNullElse"),
        "org.springframework.http.ResponseEntity", Set.of("ok"),
        "org.springframework.http.ResponseEntity.BodyBuilder", Set.of("body")
    );

    // The calls whose answer holds what they are called on.
    private static final Map<String, Set<String>> KEEPING = Map.of(
        "java.lang.String", Set.of(
            "concat", "formatted", "intern", "repeat", "strip", "stripLeading", "stripTrailing", "toLowerCase",
            "toString", "toUpperCase", "trim"
        ),
        "java.lang.StringBuilder", Set.of("append", "toString"),
        "java.lang.StringBuffer", Set.of("append", "toString")
    );

    private static final Set<String> HOLDERS = Set.of(
        "java.lang.StringBuilder", "java.lang.StringBuffer", "org.springframework.http.HttpEntity",
        "org.springframework.http.ResponseEntity"
    );

    // The calls that ask whether there is a value, and nothing about what it holds.
    private static final Set<String> PRESENCE = Set.of(
        "hasLength", "hasText", "isBlank", "isEmpty", "isNotBlank", "isNotEmpty", "isNull", "length", "nonNull"
    );

    /**
     * Reads a handler.
     *
     * @param method the handler
     * @param sent   the parameters the caller fills
     * @param state  the visitor state
     * @return what the handler answers with
     */
    static ReturnedText of(MethodTree method, Collection<Symbol> sent, VisitorState state) {
        Reader reader = new Reader(state);
        reader.scan(method.getBody(), null);
        return reader.answer(sent);
    }

    /**
     * Whether a media type is one a browser renders as a page.
     *
     * @param type the media type, as text or as the constant that names it
     * @return whether it is
     */
    static boolean page(CharSequence type) {
        return PAGE.matcher(type).find();
    }

    /**
     * The places at which a value of the request enters the answer as it was sent.
     *
     * @return the uses of the parameters, each once
     */
    List<IdentifierTree> echoed() {
        return this.text
            ? List.of() : this.returned.stream().flatMap(this::values).distinct().toList();
    }

    private Stream<IdentifierTree> values(@Nullable ExpressionTree expression) {
        return switch (expression) {
            case ParenthesizedTree grouped -> this.values(grouped.getExpression());
            case ConditionalExpressionTree choice -> Stream.of(
                choice.getTrueExpression(), choice.getFalseExpression()
            ).flatMap(this::values);
            case BinaryTree joined when joined.getKind() == Tree.Kind.PLUS -> Stream.of(
                joined.getLeftOperand(), joined.getRightOperand()
            ).flatMap(this::values);
            case MethodInvocationTree call -> this.held(call);
            case NewClassTree made when HOLDERS.contains(owner(ASTHelpers.getSymbol(made))) -> made.getArguments()
                .stream().flatMap(this::values);
            case IdentifierTree name -> this.named(name);
            case null, default -> Stream.of();
        };
    }

    private Stream<IdentifierTree> held(MethodInvocationTree call) {
        Symbol.MethodSymbol method = ASTHelpers.getSymbol(call);
        Stream<? extends ExpressionTree> arguments = names(HOLDING, method)
            ? call.getArguments().stream() : Stream.of();
        Stream<ExpressionTree> receiver = names(KEEPING, method)
            ? Optional.ofNullable(ASTHelpers.getReceiver(call)).stream() : Stream.of();
        return Stream.concat(receiver, arguments).flatMap(this::values);
    }

    private Stream<IdentifierTree> named(IdentifierTree name) {
        Symbol symbol = ASTHelpers.getSymbol(name);
        return this.sent.contains(symbol) ? Stream.of(name) : this.values(this.locals.get(symbol));
    }

    private static boolean names(Map<String, Set<String>> calls, Symbol method) {
        return calls.getOrDefault(owner(method), Set.of()).contains(method.getSimpleName().toString());
    }

    private static String owner(Symbol member) {
        return member.owner.getQualifiedName().toString();
    }

    /**
     * Collects what a handler returns, what its local variables hold, and what it judges.
     */
    private static final class Reader extends TreeScanner<@Nullable Boolean, @Nullable Void> {

        private final VisitorState state;
        private final List<ExpressionTree> returned;
        private final Map<Symbol, ExpressionTree> locals;
        private final Set<Symbol> judged;
        private final List<String> types;

        private Reader(VisitorState state) {
            this.state = state;
            this.returned = new ArrayList<>();
            this.locals = new HashMap<>();
            this.judged = new HashSet<>();
            this.types = new ArrayList<>();
        }

        private ReturnedText answer(Collection<Symbol> parameters) {
            Set<Symbol> unjudged = new HashSet<>(parameters);
            unjudged.removeAll(this.judged);
            return new ReturnedText(
                List.copyOf(this.returned), Map.copyOf(this.locals), Set.copyOf(unjudged),
                this.types.stream().anyMatch(type -> !page(type))
            );
        }

        @Override
        public Boolean visitLambdaExpression(LambdaExpressionTree lambda, @Nullable Void unused) {
            return Boolean.FALSE;
        }

        @Override
        public Boolean visitClass(ClassTree nested, @Nullable Void unused) {
            return Boolean.FALSE;
        }

        @Override
        public @Nullable Boolean visitReturn(ReturnTree answer, @Nullable Void unused) {
            Optional.ofNullable(answer.getExpression()).ifPresent(this.returned::add);
            return super.visitReturn(answer, null);
        }

        @Override
        public @Nullable Boolean visitVariable(VariableTree variable, @Nullable Void unused) {
            Symbol symbol = ASTHelpers.getSymbol(variable);
            Optional.ofNullable(variable.getInitializer())
                .filter(_ -> ASTHelpers.isConsideredFinal(symbol))
                .ifPresent(value -> this.locals.put(symbol, value));
            return super.visitVariable(variable, null);
        }

        @Override
        public @Nullable Boolean visitIf(IfTree branch, @Nullable Void unused) {
            this.judge(branch.getCondition());
            return super.visitIf(branch, null);
        }

        @Override
        public @Nullable Boolean visitConditionalExpression(ConditionalExpressionTree choice, @Nullable Void unused) {
            this.judge(choice.getCondition());
            return super.visitConditionalExpression(choice, null);
        }

        @Override
        public @Nullable Boolean visitMethodInvocation(MethodInvocationTree call, @Nullable Void unused) {
            this.typed(call).ifPresent(this.types::add);
            return super.visitMethodInvocation(call, null);
        }

        // A condition judges a value when it hands it to a call, or asks it more than whether it is there.
        private void judge(ExpressionTree condition) {
            new TreeScanner<@Nullable Boolean, @Nullable Void>() {

                @Override
                public @Nullable Boolean visitMethodInvocation(MethodInvocationTree call, @Nullable Void unused) {
                    if (!PRESENCE.contains(ASTHelpers.getSymbol(call).getSimpleName().toString())) {
                        Stream.concat(
                            Optional.ofNullable(ASTHelpers.getReceiver(call)).stream(), call.getArguments().stream()
                        ).flatMap(value -> Optional.ofNullable(ASTHelpers.getSymbol(value)).stream())
                            .forEach(Reader.this.judged::add);
                    }
                    return super.visitMethodInvocation(call, null);
                }
            }.scan(condition, null);
        }

        // The media type a call gives the answer, as it is written, empty for a call that gives none.
        private Optional<String> typed(MethodInvocationTree call) {
            String name = ASTHelpers.getSymbol(call).getSimpleName().toString();
            List<? extends ExpressionTree> arguments = call.getArguments();
            if (CONTENT_TYPES.contains(name)) {
                return arguments.stream().findFirst().flatMap(this::written);
            }
            return HEADERS.contains(name) && arguments.size() > 1 && isContentType(arguments.getFirst())
                ? this.written(arguments.get(1)) : Optional.empty();
        }

        private static boolean isContentType(ExpressionTree header) {
            return CONTENT_TYPE.equalsIgnoreCase(String.valueOf(ASTHelpers.constValue(header)));
        }

        private Optional<String> written(ExpressionTree type) {
            return Optional.ofNullable(ASTHelpers.constValue(type, String.class))
                .or(() -> Optional.ofNullable(this.state.getSourceForNode(type)));
        }
    }
}

package eu.ciechanowiec.airness.errorprone.spring;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.google.errorprone.util.MoreAnnotations;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.VariableTree;
import com.sun.tools.javac.code.Symbol;
import eu.ciechanowiec.airness.errorprone.KnownTypes;
import java.io.Serial;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.lang.model.element.AnnotationMirror;

/**
 * Refuses a value of the request that a handler answers with unescaped, as text a browser renders as a page.
 *
 * <p>A handler that answers with the text itself, rather than with a view, answers a browser with {@code text/html}
 * unless it says otherwise, because that is what the browser asks for first. A value of the request that stands in
 * that text unescaped is markup, so a crafted link runs a script of whoever wrote it in the session of whoever
 * follows it. Templates escape what they print, which is why a handler of this shape is the one place such a value
 * gets through.
 *
 * <p>A handler is judged when it returns text, or a response entity, as the body of the answer, and no media type a
 * browser shows as something other than a page is declared by its mapping, by the mapping of its class or in its
 * body. {@link ReturnedText} says which values count as written into the answer. A value that reached it through any
 * call that does more than put text together is passed over, since that call is where it is escaped, and so is a
 * value the handler judged first and a parameter a {@code @Pattern} constrains.
 *
 * <p>What the check does not reach is named here rather than guessed at: text a builder collects over several
 * statements, a value read out of a record or a bean, a value that is no text parameter of the handler, such as one
 * read with {@code request.getParameter}, an {@link Optional} or a map, a body answered as bytes, a page written on
 * the servlet response, and a handler that answers later, through a future or a reactive type.
 */
@BugPattern(
    summary = "Escape the value of the request that this handler answers with as a page",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessSpringTextIsEscaped extends BugChecker implements MethodTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String BINDING = "org.springframework.web.bind.annotation.";

    private static final String CLASS_MAPPING = BINDING + "RequestMapping";

    private static final List<String> MAPPINGS = List.of(
        CLASS_MAPPING, BINDING + "GetMapping", BINDING + "PostMapping", BINDING + "PutMapping",
        BINDING + "PatchMapping", BINDING + "DeleteMapping"
    );

    private static final List<String> BODIES = List.of(BINDING + "ResponseBody", BINDING + "RestController");

    // What fills a parameter with something the caller chose. A parameter with no annotation is one too, because
    // Spring reads a simple type without one as a request parameter.
    private static final List<String> SENT = List.of(
        BINDING + "RequestParam", BINDING + "RequestHeader", BINDING + "CookieValue", BINDING + "PathVariable",
        BINDING + "MatrixVariable", BINDING + "RequestBody", BINDING + "RequestPart"
    );

    private static final String CONSTRAINT = "jakarta.validation.constraints.Pattern";

    private static final List<String> TEXT = List.of("java.lang.CharSequence");

    // An entity is the body of the answer wherever it is returned, and text only where the handler says so.
    private static final List<String> ENTITY = List.of("org.springframework.http.HttpEntity");

    private static final List<String> ANSWERED = List.of(TEXT.getFirst(), ENTITY.getFirst());

    private static final String MESSAGE = "The answer holds this value as the caller sent it, and a browser renders "
        + "the answer as a page, so a crafted link runs a script in the session of whoever follows it. Answer with a "
        + "template, which escapes what it prints, or escape the value with HtmlUtils.htmlEscape, or declare what "
        + "the text is, such as produces = MediaType.TEXT_PLAIN_VALUE.";

    @Override
    public Description matchMethod(MethodTree method, VisitorState state) {
        Symbol.MethodSymbol symbol = ASTHelpers.getSymbol(method);
        if (SourceSets.production(state) && answersPage(symbol, state)) {
            ReturnedText.of(method, sent(method, state), state).echoed().forEach(
                value -> state.reportMatch(this.buildDescription(value).setMessage(MESSAGE).build())
            );
        }
        return Description.NO_MATCH;
    }

    private static boolean answersPage(Symbol.MethodSymbol method, VisitorState state) {
        return annotated(method, MAPPINGS, state) && answersBody(method, state)
            && produced(method, MAPPINGS).or(() -> produced(method.owner, List.of(CLASS_MAPPING)))
                .map(types -> types.stream().anyMatch(ReturnedText::page)).orElse(true);
    }

    private static boolean answersBody(Symbol.MethodSymbol method, VisitorState state) {
        boolean body = annotated(method, BODIES, state) || annotated(method.owner, BODIES, state);
        return KnownTypes.isAnyOf(method.getReturnType(), body ? ANSWERED : ENTITY, state);
    }

    private static boolean annotated(Symbol symbol, Collection<String> annotations, VisitorState state) {
        return annotations.stream().anyMatch(annotation -> ASTHelpers.hasAnnotation(symbol, annotation, state));
    }

    // The media types a mapping declares, empty when it declares none.
    private static Optional<List<String>> produced(Symbol symbol, Collection<String> mappings) {
        return mappings.stream()
            .flatMap(mapping -> MoreAnnotations.getAnnotation(symbol, mapping).stream())
            .map(AirnessSpringTextIsEscaped::produced)
            .filter(types -> !types.isEmpty())
            .findFirst();
    }

    private static List<String> produced(AnnotationMirror mapping) {
        return mapping.getElementValues().entrySet().stream()
            .filter(element -> element.getKey().getSimpleName().contentEquals("produces"))
            .flatMap(element -> MoreAnnotations.asStrings(element.getValue()))
            .toList();
    }

    private static Set<Symbol> sent(MethodTree method, VisitorState state) {
        return method.getParameters().stream()
            .filter(parameter -> sent(parameter, state))
            .map(ASTHelpers::getSymbol)
            .collect(Collectors.toUnmodifiableSet());
    }

    private static boolean sent(VariableTree parameter, VisitorState state) {
        Symbol symbol = ASTHelpers.getSymbol(parameter);
        boolean bound = symbol.getRawAttributes().isEmpty() || annotated(symbol, SENT, state);
        return bound && KnownTypes.isAnyOf(symbol.type, TEXT, state)
            && !ASTHelpers.hasAnnotation(symbol, CONSTRAINT, state);
    }
}

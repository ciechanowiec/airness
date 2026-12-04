package eu.ciechanowiec.airness.governance.spring.module;

import eu.ciechanowiec.airness.governance.java.JavaCode;
import eu.ciechanowiec.airness.governance.spring.SpringTypes;
import eu.ciechanowiec.airness.governance.template.FragmentCall;
import eu.ciechanowiec.airness.governance.template.TemplateCallRules;
import eu.ciechanowiec.airness.governance.template.TemplateIndex;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The view names a module's controllers hand back, read against the markup the module ships.
 *
 * <p>A handler that returns a view name states a template in a string, and nothing compiles that
 * string. The template is found by name at the moment a request is answered, so a template renamed or
 * moved leaves every handler that named it compiling, passing every analyzer, and failing on the first
 * request that reaches it. That is the same defect the rule over fragment calls reaches from the other
 * side, and the two share {@link TemplateIndex} so that a name means one thing to both of them.
 *
 * <p>A name is read where it is written plainly, which in practice means a constant rather than a
 * literal, because a handler that returns the same view from four branches names it once and returns
 * the name. A name this cannot resolve to a written string is passed over rather than guessed at, and
 * so is a name a handler builds, since a view chosen at runtime is not a fact about the source. Both
 * are named as statically unassessed rather than left out in silence, so a report cannot read the
 * rules as having checked them.
 *
 * <p>What a redirect or a forward names is an address rather than a template, so neither is read here.
 * An address is answered by a mapping, which is a different question from the one this asks.
 */
@UtilityClass
final class SpringViewRules {

    private static final Pattern CONSTANT = Pattern.compile(
        "static\\s+final\\s+String\\s+(\\w+)\\s*=\\s*\"([^\"]*)\""
    );

    // What a handler returns when it names an address rather than a template.
    private static final Set<String> DISPATCHED = Set.of("redirect:", "forward:");

    // What parts a view name is written in when it reaches a fragment of a page rather than a page.
    private static final String SEPARATOR = "::";

    // What an address opens with. A view name is resolved against a prefix and so never does.
    private static final String ROOTED = "/";

    /**
     * Every view name a controller of the module hands back that reaches no template it ships.
     *
     * @param types the module already read
     * @param index the markup the module ships
     * @return one offence per unresolved name, by source and line
     */
    static List<String> unresolvedViews(SpringTypes types, TemplateIndex index) {
        return types.all().stream()
            .filter(SpringTypes.Declared::production)
            .flatMap(source -> unresolved(source, index))
            .toList();
    }

    /**
     * Every explicit argument list in a resolvable fragment view that differs from its declaration.
     *
     * @param types the module already read
     * @param index the markup the module ships
     * @return one offence per mismatched view name, by source and line
     */
    static List<String> miscountedViewArguments(SpringTypes types, TemplateIndex index) {
        return types.all().stream()
            .filter(SpringTypes.Declared::production)
            .flatMap(source -> miscounted(source, index))
            .toList();
    }

    /**
     * Every view a controller of the module hands back that no static rule can read, because it is
     * chosen when the request is answered or named by a constant this source does not declare.
     *
     * <p>These are not offences: a view selected at runtime is ordinary. They are named so that a
     * report does not present the view rules as having read them. What renders is assessed only by a run
     * of the application reaching the handler's address, which the browser sweep's route accounting
     * requires.
     *
     * @param types the module already read
     * @return one line per such view, by source and line
     */
    static List<String> unassessedViews(SpringTypes types) {
        return types.all().stream()
            .filter(SpringTypes.Declared::production)
            .flatMap(SpringViewRules::unassessed)
            .toList();
    }

    private static Stream<String> unassessed(SpringTypes.Declared source) {
        Map<String, String> constants = constants(source.quoted());
        Stream<Integer> foreign = SpringViewNames.in(source).stream()
            .filter(found -> value(constants, found.written()).isEmpty())
            .map(SpringViewNames.Reference::offset);
        return Stream.concat(SpringViewNames.chosen(source).stream(), foreign)
            .sorted()
            .map(
                at -> source.source() + ": line " + JavaCode.lineOf(source.text(), at)
                    + ": the view is not written in this source, so no template rule reads it;"
                    + " a run reaching the handler's address assesses what it renders"
            );
    }

    private static Stream<String> unresolved(SpringTypes.Declared source, TemplateIndex index) {
        String read = source.quoted();
        Map<String, String> constants = constants(read);
        return SpringViewNames.in(source).stream().flatMap(
            found -> reported(source, index, constants, found)
        );
    }

    private static Stream<String> miscounted(SpringTypes.Declared source, TemplateIndex index) {
        String read = source.quoted();
        Map<String, String> constants = constants(read);
        return SpringViewNames.in(source).stream().flatMap(
            found -> argumentOffences(source, index, constants, found)
        );
    }

    private static Stream<String> reported(
        SpringTypes.Declared source, TemplateIndex index, Map<String, String> constants, SpringViewNames.Reference found
    ) {
        return value(constants, found.written())
            .filter(SpringViewRules::names)
            .filter(view -> !reaches(index, view))
            .map(view -> offence(source, found.offset(), view))
            .stream();
    }

    private static Stream<String> argumentOffences(
        SpringTypes.Declared source, TemplateIndex index, Map<String, String> constants, SpringViewNames.Reference found
    ) {
        return value(constants, found.written())
            .filter(SpringViewRules::names)
            .stream()
            .flatMap(
                view -> TemplateCallRules.calls(view)
                    .stream()
                    .filter(FragmentCall::argumentsListed)
                    .flatMap(
                        call -> declaredArguments(index, call)
                            .filter(call::rejects)
                            .map(
                                declared -> argumentOffence(
                                    source,
                                    found.offset(),
                                    new ArgumentMismatch(view, call, declared)
                                )
                            ).stream()
                    )
            );
    }

    private static Optional<List<String>> declaredArguments(TemplateIndex index, FragmentCall call) {
        return index.template(call.template())
            .flatMap(template -> index.fragment(template, call.fragment()));
    }

    // What the written name says, which a literal says itself and a constant says where it was declared.
    // A constant declared in another source says nothing here, and is passed over.
    private static Optional<String> value(Map<String, String> constants, String written) {
        return written.startsWith("\"")
            ? Optional.of(written.substring(1, written.length() - 1))
            : Optional.ofNullable(constants.get(written));
    }

    // Whether a string is a view name at all. An address, an empty string and a sentence are each
    // returned from a controller for reasons that have nothing to do with a template.
    private static boolean names(String view) {
        boolean addressed = view.isEmpty()
            || view.startsWith(ROOTED)
            || DISPATCHED.stream().anyMatch(view::startsWith);
        return !addressed && (!view.contains(" ") || view.contains(SEPARATOR));
    }

    // Whether the markup answers the name, read the same way a fragment expression written in a
    // document is read, since a view name reaching a fragment is written in exactly that shape.
    private static boolean reaches(TemplateIndex index, String view) {
        List<FragmentCall> calls = TemplateCallRules.calls(view);
        return calls.isEmpty() || calls.stream().allMatch(call -> answered(index, call));
    }

    private static boolean answered(TemplateIndex index, FragmentCall call) {
        Optional<Path> template = index.template(call.template());
        return template.isPresent()
            && (call.whole() || index.fragment(template.orElseThrow(), call.fragment()).isPresent());
    }

    private static Map<String, String> constants(String read) {
        return CONSTANT.matcher(read).results().collect(
            Collectors.toMap(match -> match.group(1), match -> match.group(2), (first, _) -> first)
        );
    }

    private static String offence(SpringTypes.Declared source, int at, String view) {
        return source.source() + ": line " + JavaCode.lineOf(source.text(), at) + ": "
            + "the view name " + view + " reaches no template this module ships, so the handler that"
            + " returns it answers its first request with a template that could not be found";
    }

    private static String argumentOffence(SpringTypes.Declared source, int at, ArgumentMismatch mismatch) {
        FragmentCall call = mismatch.call();
        return source.source() + ": line " + JavaCode.lineOf(source.text(), at) + ": the view name "
            + mismatch.view() + " hands " + call.arguments() + " argument(s) to the fragment " + call.fragment()
            + ", which is declared to take " + mismatch.declared().size() + "; required names: " + mismatch.declared()
            + "; state the declaration's argument list"
            + " in the returned fragment expression";
    }

    private record ArgumentMismatch(String view, FragmentCall call, List<String> declared) {
    }
}

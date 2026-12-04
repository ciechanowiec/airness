package eu.ciechanowiec.airness.governance.node;

import eu.ciechanowiec.airness.governance.java.JavaCode;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Locates every rule a JavaScript, TypeScript or stylesheet source turns off, one entry per rule.
 *
 * <p>These are the directives the node gates honour: ESLint's, Oxlint's and Stylelint's disable comments,
 * Biome's ignore comments, and TypeScript's {@code @ts-ignore}, {@code @ts-expect-error} and
 * {@code @ts-nocheck}. A disable comment naming three rules sets three aside, as an annotation naming three
 * does in Java, and one naming no rule sets every rule aside and counts once. The text after {@code --} is the
 * reason, which is prose about the suppression rather than a rule. A directive is read only at the start of a
 * comment, where the tools read it. ESLint's inline configuration, a block comment opening with the bare word
 * {@code eslint} and mapping rules to settings, counts once per rule it names, because it can switch a rule off
 * or loosen its options for the whole file. A TypeScript directive counts in a JSDoc comment as well, which the
 * compiler reads as readily as a line comment. The coverage directives of V8, c8 and Istanbul count too, because they
 * delete the measurement the coverage floor reads, and so do the secret scan's {@code gitleaks:allow} and the
 * layout sweep's exemption attribute, each of which turns a rule off where it stands. So do the release tags knip
 * honours, {@code @public}, {@code @beta} and {@code @alias} in every run and {@code @internal} in the production
 * run, each of which takes the export below it out of the dead-code rule. knip reads a tag anywhere in a block
 * comment and in a line comment that stands on a line of its own, so the count reads them there, once per comment
 * whatever else it carries, since one comment sets one export aside however many of the tags it names.
 */
@UtilityClass
public final class NodeSuppressions {

    /**
     * The file name extensions whose sources carry these directives.
     */
    public static final Set<String> EXTENSIONS = Set.of(
        "ts", "tsx", "mts", "cts", "js", "jsx", "mjs", "cjs", "css", "scss"
    );

    private static final Pattern DISABLE = Pattern.compile(
        "(?://|/\\*)\\s*((?:eslint|oxlint|stylelint)-disable(?:-next-line|-line)?)(?=[\\s*]|$)([^\\n]*)"
    );
    private static final Pattern BIOME = Pattern.compile("(?://|/\\*)\\s*(biome-ignore(?:-all|-start)?)\\s+([^\\s:]+)");
    // ESLint's inline configuration: a block comment opening with the bare word eslint, whose body maps each
    // rule it names to a severity and options, up to the reason after -- or the end of the comment.
    private static final Pattern INLINE_CONFIG = Pattern.compile("/\\*\\s*eslint\\s((?:(?!\\*/).)*)", Pattern.DOTALL);
    private static final String INLINE_CONFIG_NAME = "eslint";
    private static final Pattern TYPESCRIPT = Pattern.compile(
        "(?://|/\\*+)\\s*(@ts-(?:ignore|expect-error|nocheck))\\b"
    );
    // The coverage directives delete the measurement the per-file coverage floor reads, which no other
    // suppression does, so each counts like a disabled rule. The closing "stop" of a range was counted at its
    // start. The secret scan's line marker and the layout sweep's exemption attribute turn a rule off too.
    private static final Pattern COVERAGE = Pattern.compile(
        "(?://|/\\*)\\s*((?:v8|c8|istanbul) ignore)(?!\\s+stop)(?:\\s+([\\w-]+))?"
    );
    private static final Pattern BARE = Pattern.compile("gitleaks:allow|data-airness-layout(?:=|['\"]\\s*:)");
    // knip's comment forms: a block comment, of any opening, and a line comment with nothing before it on its line.
    private static final Pattern COMMENT = Pattern.compile(
        "/\\*.*?(?:\\*/|\\z)|(?m:^[ \\t]*)//[^\\n]*", Pattern.DOTALL
    );
    // knip reads a tag as @ and every letter, digit and underscore after it, so @publicly is a tag of its own.
    private static final Pattern RELEASE_TAG = Pattern.compile("@(?:public|internal|beta|alias)(?![A-Za-z0-9_])");
    private static final String RELEASE_TAG_TOOL = "knip ";
    private static final String REASON = "--";
    private static final String COMMENT_END = "*/";

    /**
     * Whether a file is a source these directives can appear in.
     *
     * @param name the file name
     * @return whether its extension is one of {@link #EXTENSIONS}
     */
    public static boolean readable(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * Every rule the source suppresses, in source order within each kind of directive.
     *
     * @param source the decoded text of a source
     * @return one entry per suppressed rule, naming its line and the rule
     */
    public static List<String> in(String source) {
        return Stream.of(
            DISABLE.matcher(source).results().flatMap(match -> disabled(source, match)),
            INLINE_CONFIG.matcher(source).results().flatMap(match -> configured(source, match)),
            BIOME.matcher(source).results().map(match -> entry(source, match, match.group(1) + ' ' + match.group(2))),
            TYPESCRIPT.matcher(source).results().map(match -> entry(source, match, match.group(1))),
            COVERAGE.matcher(source).results().map(match -> entry(source, match, match.group(1))),
            BARE.matcher(source).results().map(match -> entry(source, match, match.group())),
            COMMENT.matcher(source).results().flatMap(comment -> released(source, comment))
        ).flatMap(stream -> stream).toList();
    }

    private static Stream<String> released(String source, MatchResult comment) {
        Matcher tag = RELEASE_TAG.matcher(comment.group());
        return tag.find() ? Stream.of(
            "line %d: %s%s".formatted(
                JavaCode.lineOf(source, comment.start() + tag.start()), RELEASE_TAG_TOOL, tag.group()
            )
        ) : Stream.empty();
    }

    private static Stream<String> disabled(String source, MatchResult match) {
        String rest = match.group(2);
        int end = rest.indexOf(COMMENT_END);
        String body = end >= 0 ? rest.substring(0, end) : rest;
        int reason = body.indexOf(REASON);
        List<String> rules = Stream.of((reason >= 0 ? body.substring(0, reason) : body).split(",", -1))
            .map(String::strip).filter(rule -> !rule.isEmpty()).toList();
        String directive = match.group(1);
        return rules.isEmpty() ? Stream.of(entry(source, match, directive + " (every rule)"))
            : rules.stream().map(rule -> entry(source, match, directive + ' ' + rule));
    }

    private static Stream<String> configured(String source, MatchResult match) {
        String body = match.group(1);
        int reason = body.indexOf(REASON);
        return TopLevelParts.of(reason >= 0 ? body.substring(0, reason) : body).stream()
            .map(pair -> pair.split(":", 2)[0].strip().replace("\"", "").replace("'", ""))
            .filter(rule -> !rule.isEmpty())
            .map(rule -> entry(source, match, INLINE_CONFIG_NAME + ' ' + rule));
    }

    private static String entry(String source, MatchResult match, String rule) {
        return "line %d: %s".formatted(JavaCode.lineOf(source, match.start()), rule);
    }
}

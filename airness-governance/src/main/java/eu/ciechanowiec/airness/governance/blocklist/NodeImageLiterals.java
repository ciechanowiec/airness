package eu.ciechanowiec.airness.governance.blocklist;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.java.JavaCode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads the container images a node project's services wrapper names: the {@code image} of every container
 * handed to {@code withServices}, and the image of every one-off container a step starts through
 * {@code services.once}.
 *
 * <p>Only a source that imports {@code @airness/node/services} is read, because an {@code image} key elsewhere is
 * as often a picture as a container, and comments are blanked first, so a call a comment quotes is not read. The
 * image of a one-off container is read only where it carries a tag or a digest, because {@code once} is a name
 * other objects use too, and a one-word argument says nothing about what it is.
 *
 * <p>A reference is read where it is written out in quotes, or in backquotes holding no placeholder, and where it
 * is a constant: one the same source declares, or one the source imports by name from a module beside it, which
 * is how one image is shared between the wrapper and the code that runs it. That import is followed one step,
 * and the caller resolves the module. A reference built from parts, through a placeholder, or from a constant a
 * module re-exports is not read: that is the documented limit of a reader that has no compiler.
 */
@UtilityClass
public final class NodeImageLiterals {

    private static final String SERVICES = "@airness/node/services";
    private static final String LITERAL
        = "(?:'(?<single>[^'\\\\\\n]*)'|\"(?<double>[^\"\\\\\\n]*)\"|`(?<template>[^`$\\\\]*)`)";
    private static final String IDENTIFIER = "[A-Za-z_$][\\w$]*";
    private static final String NAMED = "(?<name>" + IDENTIFIER + ")";
    private static final Pattern IMAGE = Pattern.compile(
        "\\bimage\\s*:\\s*(?:" + LITERAL + "|" + NAMED + ")(?=\\s*[,}\\n])"
    );
    private static final Pattern ONCE = Pattern.compile(
        "\\.\\s*once\\s*\\(\\s*(?:" + LITERAL + "|" + NAMED + ")\\s*,"
    );
    private static final Pattern CONSTANT = Pattern.compile(
        "\\bconst\\s+" + NAMED + "\\s*(?::\\s*string\\s*)?=\\s*" + LITERAL + "(?=\\s*(?:as\\s+const\\s*)?(?:;|\\n|$))"
    );
    private static final Pattern IMPORT = Pattern.compile(
        "\\bimport\\s+(?:type\\s+)?\\{(?<names>[^}]*)}\\s*from\\s*['\"](?<module>\\.{1,2}/[^'\"]+)['\"]"
    );
    private static final Pattern IMPORTED = Pattern.compile(
        "^\\s*(?:type\\s+)?(?<exported>" + IDENTIFIER + ")(?:\\s+as\\s+(?<local>" + IDENTIFIER + "))?\\s*$"
    );
    // Strings first, so a quoted "//" opens no comment, then both comment forms. A regular expression literal is
    // not told apart, so a "//" inside one blanks the rest of its line, which holds no image.
    private static final Pattern TOKEN = Pattern.compile(
        "(?s)'(?:\\\\.|[^'\\\\\\n])*+'|\"(?:\\\\.|[^\"\\\\\\n])*+\"|`(?:\\\\.|[^`\\\\])*+`|/\\*.*?\\*/|//[^\\n]*"
    );
    private static final List<String> LITERAL_GROUPS = List.of("single", "double", "template");
    private static final String NAME = "name";
    private static final String NAMES = "names";
    private static final String MODULE = "module";
    private static final String EXPORTED = "exported";
    private static final String LOCAL = "local";
    private static final String COMMENT = "/";
    private static final String TAG_OR_DIGEST = ":@";
    private static final char NEWLINE = '\n';
    private static final char SPACE = ' ';

    /**
     * Every image reference the wrapper source names, written out or held in a constant.
     *
     * @param source  the TypeScript or JavaScript source
     * @param modules the text of a module the source imports, by the relative specifier it imports it with, empty
     *                when there is none
     * @return the references with the lines that name them, in source order
     */
    public static List<Located<String>> in(CharSequence source, Function<String, Optional<String>> modules) {
        String code = withoutComments(source);
        if (!code.contains(SERVICES)) {
            return List.of();
        }
        Map<String, String> declared = new HashMap<>(constants(code));
        imported(code, modules).forEach(declared::putIfAbsent);
        Stream<Located<String>> images = IMAGE.matcher(code).results().map(match -> located(code, match, declared));
        Stream<Located<String>> once = ONCE.matcher(code).results().map(match -> located(code, match, declared))
            .filter(located -> located.value().chars().anyMatch(character -> TAG_OR_DIGEST.indexOf(character) >= 0));
        return Stream.concat(images, once)
            .filter(located -> JavaImageLiterals.REFERENCE.matcher(located.value()).matches())
            .sorted(Comparator.comparingInt(Located::line))
            .toList();
    }

    private static Located<String> located(String code, MatchResult match, Map<String, String> declared) {
        String value = literal(match)
            .or(() -> Optional.ofNullable(match.group(NAME)).map(declared::get))
            .orElse("");
        return new Located<>(JavaCode.lineOf(code, match.start()), value);
    }

    private static Optional<String> literal(MatchResult match) {
        return LITERAL_GROUPS.stream().map(match::group).filter(Objects::nonNull).findFirst();
    }

    // Every string constant the code declares, under its name. The initialiser is one literal and the whole of the
    // value, so a constant built from parts is left unread rather than read as its first part.
    private static Map<String, String> constants(String code) {
        Map<String, String> found = new HashMap<>();
        CONSTANT.matcher(code).results().forEach(
            match -> literal(match).ifPresent(value -> found.putIfAbsent(match.group(NAME), value))
        );
        return found;
    }

    // The constants the code imports by name from a module beside it, under the name the code uses.
    private static Map<String, String> imported(String code, Function<String, Optional<String>> modules) {
        Map<String, String> found = new HashMap<>();
        IMPORT.matcher(code).results().forEach(
            match -> modules.apply(match.group(MODULE)).map(NodeImageLiterals::withoutComments)
                .map(NodeImageLiterals::constants)
                .ifPresent(exported -> bind(match.group(NAMES), exported, found))
        );
        return found;
    }

    private static void bind(String names, Map<String, String> exported, Map<String, String> found) {
        Stream.of(names.split(",", -1)).map(IMPORTED::matcher).filter(Matcher::matches).forEach(
            name -> Optional.ofNullable(exported.get(name.group(EXPORTED))).ifPresent(
                value -> found.putIfAbsent(Optional.ofNullable(name.group(LOCAL)).orElse(name.group(EXPORTED)), value)
            )
        );
    }

    private static String withoutComments(CharSequence source) {
        StringBuilder code = new StringBuilder(source);
        TOKEN.matcher(source).results().filter(token -> token.group().startsWith(COMMENT))
            .forEach(token -> blank(code, token));
        return code.toString();
    }

    // A comment keeps its width and its line breaks, so every line after it keeps its number.
    private static void blank(StringBuilder code, MatchResult token) {
        for (int index = token.start(); index < token.end(); index += 1) {
            if (code.charAt(index) != NEWLINE) {
                code.setCharAt(index, SPACE);
            }
        }
    }
}

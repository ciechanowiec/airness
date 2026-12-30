package eu.ciechanowiec.airness.maven.report.evidence;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Recognizes a license file by its text, for a package that states no license of its own.
 *
 * <p>A file is a license only when its words are the ones the SPDX license list publishes for it, in their order. What
 * every copy fills in or lays out for itself is passed over on both sides: letter case, punctuation and line breaks, a
 * title that names the license, the lines that say who holds the copyright and nothing else, and whether an address
 * begins
 * with {@code http} or {@code https}. One other word more or less and the file is no license this class knows. Nor is a
 * text the list
 * publishes under several identifiers, as it does for a GNU license and its {@code or-later} form, since the text does
 * not say which was meant.
 */
@UtilityClass
public final class LicenseText {

    private static final Pattern WORDS = Pattern.compile("[^a-z0-9]+");
    private static final Pattern SECURE = Pattern.compile("https://");
    private static final Pattern RESERVED = Pattern.compile("(?i)(?<!\\W)\\W*+all rights reserved\\W*+$");
    private static final Pattern ADDRESS = Pattern.compile("(?i)https?://[^\\s>)]+");
    // The sign (c) also opens the third item of a list, as in the Apache License, so it needs a year or the word after
    // it.
    private static final Pattern STATEMENT = Pattern.compile(
        "(?i)[^\\w©(]*(?:(?:portions )?copyright\\b|©|\\(c\\)\\W*(?:copyright\\b|\\d{4}\\b|<year>|\\[yyyy]))(?<rest>.*)"
    );
    // The body of a license wraps lines that begin with the word copyright. Only a statement also states a year or a
    // sign.
    private static final Pattern FILLED = Pattern.compile("(?i).*(?:\\b\\d{4}\\b|\\(c\\)|©|<year>|\\[yyyy]).*");
    // What a holder's name never says and a condition does, so a line with one of these is no mere statement.
    private static final Pattern TERMS = Pattern.compile(
        "(?i).*\\b(?:licen[cs]\\w*|permi\\w*|us(?:e|ed|es|ing|age)|grant\\w*|\\w*commercial\\w*|\\w*distribut\\w*"
            + "|modif\\w*|terms?|conditions?|restrict\\w*|prohibit\\w*|forbid\\w*|only|must|shall|may|not|under"
            + "|subject|except\\w*|notices?|provided|without|warrant\\w*|\\w*gpl\\w*)\\b.*"
    );
    private static final Pattern SENTENCE = Pattern.compile(
        "(?i).*(?<!\\b(?:inc|ltd|co|corp|llc|jr|sr|st|dr|[a-z]))[.;:!]\\s+\\S.*"
    );

    /**
     * The license a text is.
     *
     * @param text the text of a license file
     * @return its SPDX identifier, or empty when the text is not exactly one published license
     */
    public static Optional<String> identifier(String text) {
        return Optional.ofNullable(Published.TEXTS.get(words(text))).filter(ids -> ids.size() == 1)
            .map(List::getFirst);
    }

    private static String words(String text) {
        List<String> lines = text.lines().toList();
        long head = lines.stream().takeWhile(LicenseText::opening).count();
        return lines.stream().skip(head).filter(line -> !statement(line)).map(LicenseText::plain)
            .filter(line -> !line.isEmpty()).collect(Collectors.joining(" "));
    }

    // What stands above the terms: blank and ruled lines, the license's name and who holds the copyright.
    private static boolean opening(String line) {
        String plain = plain(line);
        return plain.isEmpty() || Published.TITLES.contains(plain) || holder(line);
    }

    private static boolean statement(String line) {
        String written = signed(line);
        boolean filled = FILLED.matcher(written).matches();
        boolean reserved = RESERVED.matcher(written).matches();
        boolean complete = filled || reserved;
        return complete && holder(line);
    }

    // Whether a line says who holds the copyright and nothing else.
    private static boolean holder(String line) {
        String named = ADDRESS.matcher(signed(line)).replaceAll("");
        String unreserved = RESERVED.matcher(named).replaceFirst("");
        Matcher statement = STATEMENT.matcher(unreserved);
        boolean naming = statement.matches() && bare(statement.group("rest"));
        return naming || unreserved.isBlank();
    }

    // Whether what follows the sign holds neither a word of terms nor a second sentence.
    private static boolean bare(String rest) {
        return Stream.of(TERMS, SENTENCE).noneMatch(pattern -> pattern.matcher(rest).matches());
    }

    private static String signed(String line) {
        return line.replace("&copy;", "©");
    }

    private static String plain(String line) {
        String lower = SECURE.matcher(line.toLowerCase(Locale.ROOT)).replaceAll("http://");
        return WORDS.matcher(lower).replaceAll(" ").strip();
    }

    /**
     * The published texts, read once a file has to be recognized.
     */
    @UtilityClass
    private static final class Published {

        // Read before the texts, whose own titles are passed over by it.
        private static final Set<String> TITLES = SpdxLicenses.names().entrySet().stream()
            .flatMap(license -> titles(license.getKey(), license.getValue())).collect(Collectors.toUnmodifiableSet());
        // The Mozilla Public License reads the same under this identifier, which holds only where the source files
        // carry the notice of its Exhibit B, so the text never says it.
        private static final String NOTICED = "-no-copyleft-exception";
        private static final Map<String, List<String>> TEXTS = SpdxLicenses.names().keySet().stream()
            .filter(id -> !id.endsWith(NOTICED))
            .flatMap(id -> SpdxLicenses.text(id).map(text -> Map.entry(words(text), id)).stream())
            .collect(
                Collectors.groupingBy(
                    Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toUnmodifiableList())
                )
            );

        // Such as "MIT License", "The MIT License" and "The MIT License (MIT)".
        private static Stream<String> titles(String identifier, String name) {
            String id = plain(identifier);
            return Stream.of(plain(name), id, id + " license").distinct()
                .flatMap(title -> Stream.of(title, "the " + title))
                .flatMap(title -> Stream.of(title, title + ' ' + id));
        }
    }
}

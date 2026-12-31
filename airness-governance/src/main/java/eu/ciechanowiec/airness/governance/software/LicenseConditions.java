package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What each license asks for when a component is distributed, in the words of the report.
 *
 * @param conditions the conditions by license
 */
record LicenseConditions(Map<String, String> conditions) {

    private static final String RESOURCE = "/eu/ciechanowiec/airness/software/license-conditions.properties";
    private static final String NOTHING = "None.";
    private static final String UNKNOWN
        = "No summary is available. The conditions have to be determined from the license text.";
    private static final String SPDX = "https://spdx.org/licenses/";
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9.\\-]+");
    // Short names of the allowed list that the SPDX list doesn't hold, or holds under a longer name.
    private static final Set<String> UNLISTED = Set.of("GPL-2.0-with-classpath-exception", "GPL-2.0", "GPL-3.0");
    private static final Pattern OPERATORS = Pattern.compile(
        LicenseExpression.DISJUNCTION + '|' + LicenseExpression.CONJUNCTION
    );
    // A parenthesis groups licenses only in an expression. Elsewhere it belongs to the name of a license.
    private static final Pattern GROUPED = Pattern.compile(OPERATORS.pattern() + "|[()]");

    LicenseConditions {
        conditions = Map.copyOf(conditions);
    }

    static LicenseConditions shipped() {
        Properties read = new Properties();
        try (
            Reader reader = new InputStreamReader(
                Objects.requireNonNull(LicenseConditions.class.getResourceAsStream(RESOURCE), RESOURCE),
                StandardCharsets.UTF_8
            )
        ) {
            read.load(reader);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + RESOURCE, exception);
        }
        return new LicenseConditions(
            read.stringPropertyNames().stream().collect(Collectors.toUnmodifiableMap(name -> name, read::getProperty))
        );
    }

    /**
     * The licenses an expression names.
     *
     * @param expression the expression
     * @return each license once per mention
     */
    static Stream<String> named(String expression) {
        return (LicenseExpression.compound(expression) ? GROUPED : OPERATORS).splitAsStream(expression).map(
            String::strip
        ).filter(license -> !license.isEmpty());
    }

    boolean summarizes(String license) {
        return this.conditions.containsKey(license);
    }

    // Whether some alternative of the expression asks for nothing, so no text has to accompany the component.
    boolean free(String expression) {
        return Stream.of(expression.split(LicenseExpression.DISJUNCTION, -1)).anyMatch(
            alternative -> Stream.of(alternative.split(LicenseExpression.CONJUNCTION, -1)).map(String::strip)
                .allMatch(license -> NOTHING.equals(this.conditions.get(license)))
        );
    }

    Row row(String license) {
        boolean listed = this.summarizes(license) && IDENTIFIER.matcher(license).matches()
            && !UNLISTED.contains(license);
        return new Row(
            license, listed ? SPDX + license + ".html" : "", this.conditions.getOrDefault(license, UNKNOWN)
        );
    }

    /**
     * A row of the table of conditions.
     *
     * @param name      the license
     * @param page      its page in the SPDX list, empty when it has none
     * @param condition what it asks for
     */
    public record Row(String name, String page, String condition) {
    }
}

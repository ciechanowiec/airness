package eu.ciechanowiec.airness.governance.version;

import eu.ciechanowiec.airness.governance.container.ImageReference;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * A database or a cache a project runs as a container here and as a managed service in production, with the oldest
 * major version Airness allows of it.
 *
 * <p>The minimums stand here and nowhere else. A product gets one once several projects use it and AWS offers that
 * version.
 */
public enum DataStore {

    /**
     * PostgreSQL, whose major version is its first number.
     */
    POSTGRESQL("PostgreSQL", 1, "18"),

    /**
     * Valkey, whose major version is its first number.
     */
    VALKEY("Valkey", 1, "9"),

    /**
     * MySQL, whose release series is its first two numbers, as in 8.4.
     */
    MYSQL("MySQL", 2, ""),

    /**
     * MariaDB, whose release series is its first two numbers, as in 11.8.
     */
    MARIADB("MariaDB", 2, ""),

    /**
     * Redis, whose major version is its first number.
     */
    REDIS("Redis", 1, "");

    private static final Pattern NUMBER = Pattern.compile("^v?(?<number>\\d+(?:\\.\\d+)*)");
    private static final String PGVECTOR = "pgvector/pgvector";
    private static final Pattern EXTENDED = Pattern.compile("(?:^|-)pg(?<number>\\d+)");
    private static final char LEVEL = '.';
    private static final Map<String, DataStore> IMAGES = Map.of(
        "postgres", POSTGRESQL, PGVECTOR, POSTGRESQL, "postgis/postgis", POSTGRESQL,
        "valkey/valkey", VALKEY, "valkey/valkey-bundle", VALKEY,
        "mysql", MYSQL, "mariadb", MARIADB, "redis", REDIS
    );

    private final String title;
    private final int levels;
    private final String minimum;

    DataStore(String title, int levels, String minimum) {
        this.title = title;
        this.levels = levels;
        this.minimum = minimum;
    }

    /**
     * The product an image runs.
     *
     * @param image the image a repository names
     * @return the product, empty for an image of anything else
     */
    public static Optional<DataStore> of(NamedImage image) {
        return Optional.ofNullable(IMAGES.get(ImageReference.parse(image.reference()).product()));
    }

    /**
     * The version of this product an image runs: its tag, or for pgvector, whose tag leads with the version of the
     * extension as in {@code 0.8.1-pg18}, the number after {@code pg}.
     *
     * @param image an image of this product
     * @return the version, empty when the tag names none
     */
    public Optional<String> version(NamedImage image) {
        ImageReference reference = ImageReference.parse(image.reference());
        Pattern version = PGVECTOR.equals(reference.product()) ? EXTENDED : NUMBER;
        return reference.tag().map(version::matcher).filter(Matcher::find).map(found -> found.group("number"));
    }

    /**
     * The name the product goes by.
     *
     * @return the name, as a message prints it
     */
    public String title() {
        return this.title;
    }

    /**
     * The major version of a version or a tag, as far as it names one: {@code 18} of {@code 18.4-alpine}, and
     * {@code 8.4} of {@code 8.4.9} for a product whose series has two numbers.
     *
     * @param version the version or the tag
     * @return the major version, empty for a text that starts with no number
     */
    public Optional<String> major(String version) {
        return number(version).map(
            number -> Stream.of(number.split("\\.")).limit(this.levels).collect(Collectors.joining("."))
        );
    }

    /**
     * Whether a version names more than the major version, as {@code 18.4} does and {@code 18} doesn't.
     *
     * @param version the version
     * @return whether it also names a minor version
     */
    public boolean minor(String version) {
        return number(version).filter(number -> number.split("\\.").length > this.levels).isPresent();
    }

    /**
     * Whether two versions share their major version. One that names fewer numbers than the major version has, such
     * as {@code 8} for MySQL, agrees with every version it leaves open.
     *
     * @param one   a version
     * @param other the version it is compared with
     * @return whether both can name the same major version
     */
    public boolean agree(String one, String other) {
        String left = this.major(one).orElse("");
        String right = this.major(other).orElse("");
        return (left + LEVEL).startsWith(right + LEVEL) || (right + LEVEL).startsWith(left + LEVEL);
    }

    /**
     * What is wrong with a version older than the minimum.
     *
     * @param location where the version is named
     * @param named    the version, or the image that carries it, as it is written there
     * @param version  the version or the tag
     * @return the line to report, empty when the version reaches the minimum, names no number, or the product has none
     */
    public Optional<String> outdated(String location, String named, String version) {
        return this.major(version).filter(_ -> !this.minimum.isEmpty())
            .filter(major -> new ComparableVersion(major).compareTo(new ComparableVersion(this.minimum)) < 0)
            .map(_ -> "%s: %s; run %s %s or later".formatted(location, named, this.title, this.minimum));
    }

    private static Optional<String> number(String version) {
        return Optional.of(NUMBER.matcher(version)).filter(Matcher::find).map(matched -> matched.group("number"));
    }
}

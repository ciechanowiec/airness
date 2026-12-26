package eu.ciechanowiec.airness.governance.version;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.container.ImageReference;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * Every Dockerfile runs the Node.js and the Java the build tests with.
 *
 * <p>A Node.js image names the release the toolchain pins, or a newer one of the same major version. The newer one is
 * allowed because the compliance report asks for it: a fix for a system package of the image often ships only in an
 * image of a later Node.js release, which a project must be able to take before Airness moves its toolchain. A moving
 * tag such as {@code 26-alpine} is refused, since it says nothing about the release that runs.
 *
 * <p>A Java image shares the major version of the toolchain. Its tags don't always follow the full version of the
 * JDK, so nothing more is asked. A distroless image names the major version in its repository, which is held to the
 * same rule for both.
 *
 * <p>A reference that still carries a variable is passed over, because the blocklist refuses it.
 *
 * @param images the images the Dockerfiles name
 * @param node   the Node.js release the toolchain pins
 * @param java   the Java version the toolchain pins
 */
public record RuntimeImageCheck(List<NamedImage> images, String node, String java) {

    private static final String HEADLINE
        = "Dockerfiles that run another Node.js or Java than the toolchain the build tests with";
    private static final String NODE = "node";
    private static final Pattern RELEASE = Pattern.compile("^(?<release>\\d+\\.\\d+\\.\\d+)(?<variant>(?:-.*)?)$");
    private static final Pattern DISTROLESS = Pattern.compile("distroless/(?<runtime>nodejs|java)(?<major>\\d+)");
    private static final String JAVA_RUNTIME = "java";
    // The images whose tag leads with the version of Java, after a prefix that says which build it is.
    private static final Set<String> JDKS = Set.of(
        "eclipse-temurin", "amazoncorretto", "amazoncorretto/amazoncorretto", "sapmachine", "ibm-semeru-runtimes",
        "openjdk", "mcr.microsoft.com/openjdk/jdk", "lambda/java", "amazon/aws-lambda-java",
        "ghcr.io/graalvm/jdk-community", "ghcr.io/graalvm/native-image-community"
    );
    private static final List<String> JDK_FAMILIES = List.of("azul/zulu-openjdk", "bellsoft/liberica-");
    private static final Pattern LEADING = Pattern.compile("^(?:open-|jdk-|jre-|jdk-all-)?(?<major>\\d+)");
    // The image of Maven, whose tag names the JDK after the version of Maven.
    private static final String MAVEN = "maven";
    private static final Pattern NAMED = Pattern.compile(
        "(?:jdk|temurin|corretto|semeru|sapmachine|zulu|liberica[a-z-]*)-?(?<major>\\d+)"
    );

    /**
     * Copies the images, so the check cannot change after it was asked for.
     *
     * @param images the images the Dockerfiles name
     * @param node   the Node.js release the toolchain pins
     * @param java   the Java version the toolchain pins
     */
    public RuntimeImageCheck {
        images = List.copyOf(images);
    }

    /**
     * Every image that runs another runtime.
     *
     * @return the single verdict this check produces
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(
                HEADLINE, this.images.stream().flatMap(image -> this.offence(image).stream()).distinct().toList()
            )
        );
    }

    private Optional<String> offence(NamedImage image) {
        ImageReference reference = ImageReference.parse(image.reference());
        if (reference.unresolved()) {
            return Optional.empty();
        }
        return NODE.equals(reference.product()) ? this.nodeOffence(image, reference) : this.majorOffence(
            image, reference
        );
    }

    private Optional<String> nodeOffence(NamedImage image, ImageReference reference) {
        Matcher release = RELEASE.matcher(reference.tag().orElse(""));
        String variant = release.matches() ? release.group("variant") : "";
        boolean tested = release.matches() && this.tested(release.group("release"));
        return Optional.of(
            "%s: %s; name node:%s%s, or a newer release of Node.js %s".formatted(
                image.location(), image.reference(), this.node, variant, major(this.node)
            )
        ).filter(_ -> !tested);
    }

    private boolean tested(String release) {
        return major(release).equals(major(this.node))
            && new ComparableVersion(release).compareTo(new ComparableVersion(this.node)) >= 0;
    }

    private Optional<String> majorOffence(NamedImage image, ImageReference reference) {
        Matcher distroless = DISTROLESS.matcher(reference.repository());
        if (distroless.find()) {
            boolean ofJava = JAVA_RUNTIME.equals(distroless.group("runtime"));
            return ofJava ? this.javaOffence(image, distroless.group("major"))
                : other(image, "Node.js", distroless.group("major"), major(this.node));
        }
        return javaMajor(reference.product(), reference.tag().orElse(""))
            .flatMap(major -> this.javaOffence(image, major));
    }

    private Optional<String> javaOffence(NamedImage image, String major) {
        return other(image, "Java", major, major(this.java));
    }

    private static Optional<String> other(NamedImage image, String runtime, String major, String tested) {
        return Optional.of(
            "%s: %s runs %s %s; run %s %s".formatted(
                image.location(), image.reference(), runtime, major, runtime, tested
            )
        ).filter(_ -> !major.equals(tested));
    }

    // The major version of Java an image runs, empty for an image that says nothing about it.
    private static Optional<String> javaMajor(String repository, String tag) {
        boolean jdk = JDKS.contains(repository) || JDK_FAMILIES.stream().anyMatch(repository::startsWith);
        return Stream.of(LEADING).filter(_ -> jdk).findFirst().or(
            () -> Optional.of(NAMED).filter(_ -> MAVEN.equals(repository))
        ).map(pattern -> pattern.matcher(tag))
            .filter(Matcher::find)
            .map(matched -> matched.group("major"));
    }

    private static String major(String version) {
        return version.split("\\.", 2)[0];
    }
}

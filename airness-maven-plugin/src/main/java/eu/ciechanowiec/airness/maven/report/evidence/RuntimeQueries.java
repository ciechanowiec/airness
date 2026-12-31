package eu.ciechanowiec.airness.maven.report.evidence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * How OSV is asked about the Node.js, the pnpm, the Java, the Maven and the jq a build runs, and the Node.js and Java
 * of an image.
 *
 * <p>Their own package URLs find nothing in OSV, not even for a release known to be vulnerable, so each is asked under
 * the name an ecosystem of OSV files its advisories by, and its findings are reported against its own package URL:
 *
 * <ul>
 * <li>Node.js in the ecosystem of Bitnami, which holds every advisory the Node.js project publishes for the release
 * lines it supports.
 * <li>pnpm, whose native executable is published as {@code @pnpm/exe.<platform>}, as the npm package {@code pnpm}.
 * <li>Java as the OpenJDK source package of the Ubuntu release the dev container is built on. Bitnami's advisories
 * for Java describe BellSoft's Liberica, whose versions order differently: they pass 25.0.5 and refuse 25.0.5.1, which
 * fixes it.
 * <li>Maven, which only the toolchain runs, as its core library on Maven Central. That finds no advisory filed only for
 * another library its distribution bundles.
 * <li>jq, which only the toolchain installs, as its Git repository, whose tags name its releases. That finds no
 * advisory filed for the regular expression library its executable holds.
 * </ul>
 */
@UtilityClass
public final class RuntimeQueries {

    /**
     * What the package URL of a runtime of the toolchain starts with. A runtime the toolchain pins and one an image
     * holds
     * can be the same release, and an exception that says why the first can't be exploited in the build says nothing
     * about
     * the second, which ships. So the two never share a package URL.
     */
    public static final String TOOLCHAIN = "pkg:generic/toolchain/";

    /**
     * The package URL of a Node.js an image holds, without its version.
     */
    public static final String NODE = "pkg:generic/node";

    /**
     * The package URL of an OpenJDK build an image holds, without its version.
     */
    public static final String JAVA = "pkg:generic/openjdk";

    /**
     * The package URL of pnpm's native executable, up to its platform.
     */
    public static final String PNPM = "pkg:npm/%40pnpm/exe.";

    // The Maven of the toolchain, without the toolchain's prefix and its version. No image lists one.
    private static final String MAVEN = "pkg:generic/maven";
    // The jq of the toolchain, in the same form.
    private static final String JQ = "pkg:generic/jq";
    private static final String UBUNTU = "Ubuntu:26.04:LTS";
    // Ubuntu writes the version that fixes an advisory with a revision of its own, as in 25.0.3+9-2~26.04.2, which
    // sorts after the bare release it packages. A revision above any it gives makes the same release compare as fixed.
    private static final String REVISION = "-99";
    // Ubuntu packages Java 11 under a name without the version, unlike every other.
    private static final Map<String, String> PACKAGED = Map.of("11", "openjdk-lts");

    /**
     * The query about a runtime.
     *
     * @param purl the runtime's package URL, with any qualifier
     * @return the query, whose findings name the package URL without its qualifiers, or empty for any other package
     */
    public static Optional<OsvQuery> of(String purl) {
        String version = PackageUrl.parse(purl).version();
        String artifact = purl.split("[?#]", 2)[0];
        String runtime = image(artifact);
        return Stream.of(
            Map.entry(NODE + '@', new OsvQuery(artifact, "Bitnami", "node", version)),
            Map.entry(PNPM, new OsvQuery(artifact, "npm", "pnpm", version)),
            Map.entry(JAVA + '@', new OsvQuery(artifact, UBUNTU, packaged(version), version + REVISION)),
            Map.entry(MAVEN + '@', new OsvQuery(artifact, "Maven", "org.apache.maven:maven-core", version)),
            Map.entry(JQ + '@', new OsvQuery(artifact, "GIT", "https://github.com/jqlang/jq", "jq-" + version))
        ).filter(source -> runtime.startsWith(source.getKey())).map(Map.Entry::getValue).findFirst();
    }

    /**
     * Whether a package URL names a Node.js or an OpenJDK build, of the toolchain or of an image, or the toolchain's
     * Maven or jq, which is no package of a distribution or of a language.
     *
     * @param purl the package URL
     * @return whether it names one of these
     */
    public static boolean runtime(String purl) {
        return Stream.of(NODE, JAVA, MAVEN, JQ).anyMatch(name -> image(purl).startsWith(name + '@'));
    }

    /**
     * Whether a query is one of these, about a runtime rather than about a package by its own name.
     *
     * @param query the query
     * @return whether it asks about a runtime under the name of another ecosystem
     */
    static boolean asks(OsvQuery query) {
        return of(query.artifact()).filter(asked -> asked.ecosystem().equals(query.ecosystem())).isPresent();
    }

    /**
     * The queries about several runtimes.
     *
     * @param purls the package URLs
     * @return the queries of those that name a runtime
     */
    public static List<OsvQuery> all(List<String> purls) {
        return purls.stream().map(RuntimeQueries::of).flatMap(Optional::stream).toList();
    }

    // The package URL a runtime of the toolchain would have in an image.
    private static String image(String purl) {
        return purl.startsWith(TOOLCHAIN) ? "pkg:generic/" + purl.substring(TOOLCHAIN.length()) : purl;
    }

    private static String packaged(String version) {
        String major = version.split("[.+-]", 2)[0];
        return PACKAGED.getOrDefault(major, "openjdk-" + major);
    }
}

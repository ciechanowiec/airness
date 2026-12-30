package eu.ciechanowiec.airness.governance.report;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One module's use of a resolved artifact, without discarding another module's scope.
 *
 * <p>The scope is a Maven scope for a Maven artifact, {@code build} for a build tool, and {@code production} or
 * {@code development} for an npm package: {@code production} when a workspace member reaches it through its
 * {@code dependencies} or {@code optionalDependencies}, so the product ships it, and {@code development} when only
 * {@code devDependencies} reach it. A Maven artifact of the compile or runtime scope has {@code excluded} instead in a
 * module that repackages its dependencies into one archive and leaves the artifact out of it, as the module's SBOM
 * marks it, and a component a dependency carries inside that archive, such as a Ruby gem, has {@code production}.
 *
 * @param module   reactor module coordinate
 * @param scope    Maven scope, {@code excluded} for one the archive leaves out, {@code build} for a build tool, or
 *                 the npm use
 * @param relation {@code Direct} or {@code Transitive}
 */
public record ReportUse(String module, String scope, String relation) {

    /**
     * The scope an npm package a workspace member ships has, and a component a dependency carries inside the archive
     * of a repackaging module.
     */
    public static final String PRODUCTION = "production";

    /**
     * The scope an npm package only development reaches has.
     */
    public static final String DEVELOPMENT = "development";

    /**
     * The scope a build tool has.
     */
    public static final String BUILD = "build";

    /**
     * The scope a Maven artifact has that the archive of a repackaging module leaves out, which the module's SBOM
     * marks {@code excluded} alike.
     */
    public static final String EXCLUDED = "excluded";

    private static final Set<String> SHIPPED = Set.of("compile", "runtime", PRODUCTION);
    private static final Map<String, String> LABELS = Map.of(
        "compile", "Production", "runtime", "Production", PRODUCTION, "Production", "provided", "Provided",
        "system", "Provided", "test", "Test", BUILD, "Build", DEVELOPMENT, "Development",
        EXCLUDED, "Left out of the archive"
    );

    /**
     * The use of a tool the harness pins, which a build runs of its own accord.
     *
     * @param module the module the tool is listed under
     * @return the direct build use
     */
    public static ReportUse tool(String module) {
        return new ReportUse(module, BUILD, "Direct");
    }

    /**
     * Whether this use puts the artifact into what the product ships: the production classpath of a Maven module,
     * or the production dependencies of a workspace member.
     *
     * @return whether the use is a production one
     */
    public boolean production() {
        return SHIPPED.contains(this.scope);
    }

    /**
     * The scope as a reader names it, the same for every ecosystem: {@code Production}, {@code Provided},
     * {@code Test}, {@code Build}, {@code Development} or {@code Left out of the archive}.
     *
     * @return the label
     */
    public String label() {
        return LABELS.getOrDefault(this.scope, capitalized(this.scope));
    }

    /**
     * The relation as a reader names it, {@code Direct} or {@code Transitive}, whatever case the evidence wrote.
     *
     * @return the label
     */
    public String relationLabel() {
        return capitalized(this.relation);
    }

    private static String capitalized(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
    }
}

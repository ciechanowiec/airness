package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.List;
import java.util.Set;

/**
 * Refuses a packaging whose finished archive no check reads.
 *
 * <p>The checks of a finished product open the JAR a module builds: its content, its licenses, its identity and the
 * libraries inside it. A web, enterprise, connector or enterprise bean archive has a layout of its own, which none of
 * them reads, so such a module would pass with an archive nobody inspected. It is refused at the start of the build
 * rather than passed over at its end.
 */
public final class PackagingCheck {

    private static final Set<String> UNREAD = Set.of("war", "ear", "rar", "ejb");

    private final String packaging;

    /**
     * Records the packaging of one module.
     *
     * @param packaging the packaging as Maven resolved it
     */
    public PackagingCheck(String packaging) {
        this.packaging = packaging;
    }

    /**
     * The one rule.
     *
     * @return the verdict
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(
                "Package the module as a JAR, the one archive the checks of a finished product read (a web application"
                    + " ships as an executable Spring Boot JAR)",
                UNREAD.contains(this.packaging)
                    ? List.of("<packaging>" + this.packaging + "</packaging> builds an archive no check reads")
                    : List.of()
            )
        );
    }
}

package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.ReportSeverity;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A known vulnerability the search matched to components of the project.
 *
 * @param identity    the identifier, a CVE where one exists
 * @param address     the page of the database entry, empty when no database has one
 * @param severity    the severity the database states
 * @param description the database's description, empty when it has none
 * @param status      what the build makes of it
 * @param accounts    the affected components, each group with what is recorded about it
 * @param holders     the reference of the listed component that holds an affected one no list names, by the name of
 *                    the affected one
 */
public record SoftwareFinding(
    String identity, String address, ReportSeverity severity, String description, Status status,
    List<Account> accounts, Map<String, String> holders
) {

    public SoftwareFinding {
        accounts = List.copyOf(accounts);
        holders = Map.copyOf(holders);
    }

    /**
     * What the build makes of a vulnerability.
     */
    public enum Status {

        /**
         * It requires a fix, and the build fails until it has one.
         */
        OPEN,

        /**
         * It is in a container image, and no update of the image contains a fix yet.
         */
        AWAITING,

        /**
         * A recorded reason says why it doesn't affect the project.
         */
        ACCEPTED;

        /**
         * The name the template knows the status by.
         *
         * @return such as {@code open}
         */
        public String key() {
            return this.name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Affected components that share what is recorded about them.
     *
     * @param references the references of the components
     * @param base       the base image they come from, empty when they come from none
     * @param fixed      whether a fixed version was published
     * @param reason     why the vulnerability doesn't affect the project, empty while it is not accepted
     * @param recorded   when that was recorded
     */
    public record Account(List<String> references, String base, boolean fixed, String reason, LocalDate recorded) {

        public Account {
            references = List.copyOf(references);
        }
    }
}

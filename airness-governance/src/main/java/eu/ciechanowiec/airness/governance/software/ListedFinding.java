package eu.ciechanowiec.airness.governance.software;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A vulnerability with the components of the report it affects.
 *
 * @param finding    the vulnerability
 * @param components the affected components, and what else the search named
 */
public record ListedFinding(SoftwareFinding finding, List<ReportedComponent> components) {

    private static final Pattern UNSAFE = Pattern.compile("[^a-z0-9]+");

    public ListedFinding {
        components = List.copyOf(components);
    }

    /**
     * The identifier.
     *
     * @return such as a CVE
     */
    public String identity() {
        return this.finding.identity();
    }

    /**
     * The page of the database entry.
     *
     * @return the address, empty when no database has a page for it
     */
    public String url() {
        return this.finding.address();
    }

    /**
     * Whether a database states a severity.
     *
     * @return whether the severity is known
     */
    public boolean rated() {
        return !"Unrated".equals(this.severity());
    }

    /**
     * The severity.
     *
     * @return such as {@code High}
     */
    public String severity() {
        return this.finding.severity().label();
    }

    /**
     * The description of the database.
     *
     * @return the text, empty when there is none
     */
    public String description() {
        return this.finding.description().strip();
    }

    /**
     * What the build makes of it.
     *
     * @return the key of the status
     */
    public String status() {
        return this.finding.status().key();
    }

    /**
     * The anchor of its item.
     *
     * @return the anchor, unique because one identifier has one status in the report
     */
    public String anchor() {
        return this.status() + '-' + UNSAFE.matcher(this.identity().toLowerCase(Locale.ROOT)).replaceAll("-");
    }

    /**
     * The groups of the affected components, in the order of the report.
     *
     * @return the keys of the groups, with an empty one for what the report doesn't list
     */
    public List<String> groups() {
        return Stream.concat(Arrays.stream(ComponentGroup.values()).map(ComponentGroup::key), Stream.of(""))
            .filter(key -> this.components.stream().anyMatch(component -> component.group().equals(key))).toList();
    }

    /**
     * The images that hold an affected component.
     *
     * @return the paths of their Dockerfiles
     */
    public List<String> images() {
        return this.components.stream().filter(component -> ComponentGroup.IMAGE.key().equals(component.group()))
            .flatMap(component -> component.images().stream()).distinct().sorted().toList();
    }

    /**
     * The base images the affected components come from.
     *
     * @return the images
     */
    public List<String> bases() {
        return this.origins(_ -> true).filter(base -> !base.isEmpty()).toList();
    }

    /**
     * The base images whose distribution has published a fix.
     *
     * @return the images
     */
    public List<String> fixedBases() {
        return this.origins(SoftwareFinding.Account::fixed).filter(base -> !base.isEmpty()).toList();
    }

    /**
     * The base images without a published fix.
     *
     * @return the images
     */
    public List<String> unfixedBases() {
        return this.unfixed().stream().filter(base -> !base.isEmpty()).toList();
    }

    /**
     * What has no published fix.
     *
     * @return the base images, with an empty one for components that come from none
     */
    public List<String> unfixed() {
        return this.origins(account -> !account.fixed()).toList();
    }

    /**
     * What is recorded about the affected components.
     *
     * @return the accounts
     */
    public List<ListedAccount> accounts() {
        return this.finding.accounts().stream().map(
            account -> new ListedAccount(
                this.components.stream()
                    .filter(component -> account.references().contains(component.component().reference())).toList(),
                account.reason(), account.recorded()
            )
        ).toList();
    }

    private Stream<String> origins(Predicate<SoftwareFinding.Account> wanted) {
        return this.finding.accounts().stream().filter(wanted).map(SoftwareFinding.Account::base).distinct().sorted();
    }

    /**
     * Affected components that share a recorded reason.
     *
     * @param components the components
     * @param reason     the reason
     * @param recorded   when it was recorded
     */
    public record ListedAccount(List<ReportedComponent> components, String reason, LocalDate recorded) {

        public ListedAccount {
            components = List.copyOf(components);
        }
    }
}

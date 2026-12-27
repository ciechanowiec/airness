package eu.ciechanowiec.airness.governance.metadata;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.List;

/**
 * Holds what a module's effective model publishes about the project: addresses that lead somewhere, and the owner of
 * code no public license covers.
 *
 * <p>Maven appends a module's name to the address and the source control it inherits, unless the pom that hands them
 * down says otherwise. A repository serves no page and no clone at an address like
 * {@code https://git.example/shop.git/web}, yet the module's published pom and its bill of materials state it.
 *
 * <p>A proprietary module's license file reserves every right for its holder. Without an organization the holder would
 * be the developers the pom lists, who as a rule wrote the code for someone else.
 */
public final class ModuleMetadataCheck {

    private final List<InheritedAddress> addresses;
    private final ProjectOwnership ownership;

    /**
     * Records what the module's effective model says.
     *
     * @param addresses each address the module inherits
     * @param ownership who the module belongs to, inherited or not
     */
    public ModuleMetadataCheck(List<InheritedAddress> addresses, ProjectOwnership ownership) {
        this.addresses = List.copyOf(addresses);
        this.ownership = ownership;
    }

    /**
     * Both rules.
     *
     * @return the verdicts
     */
    public List<Findings> findings() {
        boolean unowned = this.ownership.licenses().contains(ProjectLicenses.PROPRIETARY)
            && this.ownership.organization().isBlank();
        return List.of(
            new Findings(
                "Keep Maven from appending a module's name to the addresses it inherits (set"
                    + " child.project.url.inherit.append.path=\"false\" on the <project> of the pom that declares them,"
                    + " and child.scm.url.inherit.append.path, child.scm.connection.inherit.append.path and"
                    + " child.scm.developerConnection.inherit.append.path on its <scm>)",
                this.addresses.stream().filter(address -> !address.declared().equals(address.effective()))
                    .map(
                        address -> address.field() + ' ' + address.effective() + " is " + address.declared() + " in "
                            + address.coordinate()
                    ).toList()
            ),
            new Findings(
                "Name the owner of proprietary code in <organization><name>, whom the product license reserves every"
                    + " right for (a sole owner enters their own name)",
                unowned ? List.of("<organization> is not declared beside " + ProjectLicenses.PROPRIETARY) : List.of()
            )
        );
    }
}

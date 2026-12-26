package eu.ciechanowiec.airness.governance.version;

/**
 * A direct npm dependency a {@code package.json} declares.
 *
 * @param name     the name it is declared by
 * @param version  the exact version it installs
 * @param location the file and line that declare it
 */
public record NamedPackage(String name, String version, String location) {

    /**
     * The major version.
     *
     * @return the first number of the version
     */
    String major() {
        return this.version.split("\\.", 2)[0];
    }
}

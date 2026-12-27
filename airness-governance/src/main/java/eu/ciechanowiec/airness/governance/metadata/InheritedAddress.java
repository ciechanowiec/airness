package eu.ciechanowiec.airness.governance.metadata;

/**
 * One address a module inherits: what the pom that declares it says, and what the module's effective model makes of it.
 *
 * @param field      the field, such as {@code url} or {@code scm/connection}
 * @param coordinate the {@code groupId:artifactId} of the pom that declares it
 * @param declared   the address there
 * @param effective  the address the module ends up with
 */
public record InheritedAddress(String field, String coordinate, String declared, String effective) {
}
